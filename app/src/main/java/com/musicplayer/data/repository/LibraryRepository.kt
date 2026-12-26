package com.musicplayer.data.repository

import com.musicplayer.core.common.AppDispatcher
import com.musicplayer.core.common.AppError
import com.musicplayer.core.common.AppResult
import com.musicplayer.core.common.Dispatcher
import com.musicplayer.core.database.dao.AlbumDao
import com.musicplayer.core.database.dao.ArtistDao
import com.musicplayer.core.database.dao.DownloadDao
import com.musicplayer.core.database.dao.LyricsCacheDao
import com.musicplayer.core.database.dao.PlaylistDao
import com.musicplayer.core.database.dao.TrackDao
import com.musicplayer.core.database.entity.DownloadRecordEntity
import com.musicplayer.core.database.entity.PlaylistTrackCrossRef
import com.musicplayer.core.datastore.AuthSessionStore
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.model.DownloadStatus
import com.musicplayer.core.model.InstantMixResult
import com.musicplayer.core.model.InstantMixSeedKind
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.PlaylistFolderCodec
import com.musicplayer.core.model.SearchResults
import com.musicplayer.core.model.SearchTopResult
import com.musicplayer.core.model.Track
import com.musicplayer.core.network.JellyfinClientProvider
import com.musicplayer.core.network.NetworkMonitor
import com.musicplayer.core.network.wireguard.WireGuardTunnelManager
import com.musicplayer.core.search.ArtistAlbumCountResolver
import com.musicplayer.core.search.LyricsFtsHit
import com.musicplayer.core.search.SearchTextNormalizer
import com.musicplayer.core.search.SmartSearchEngine
import com.musicplayer.data.local.MediaStoreReconciler
import com.musicplayer.data.remote.JellyfinArtworkUrlBuilder
import com.musicplayer.data.remote.JellyfinMappers
import com.musicplayer.data.remote.JellyfinMappers.toDomain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.artistsApi
import org.jellyfin.sdk.api.client.extensions.instantMixApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

interface LibraryRepository {
    val isSyncing: StateFlow<Boolean>
        get() = MutableStateFlow(false)
    val lastFullSyncTimeMs: StateFlow<Long>
        get() = MutableStateFlow(0L)

    fun observeRecentlyAddedAlbums(limit: Int = 20): Flow<List<Album>>
    fun observeRecentlyPlayedTracks(limit: Int = 20): Flow<List<Track>>
    fun observeFavoriteTracks(): Flow<List<Track>>
    fun observeAllAlbums(): Flow<List<Album>>
    fun observeAllArtists(): Flow<List<Artist>>
    fun observeAllTracks(): Flow<List<Track>>
    fun observeAllPlaylists(): Flow<List<Playlist>>
    fun observeDownloadedTracks(): Flow<List<Track>>

    fun observeAlbum(albumId: String): Flow<Album?>
    fun observeAlbumTracks(albumId: String): Flow<List<Track>>
    fun observeArtist(artistId: String): Flow<Artist?>
    fun observeArtistAlbums(artistId: String): Flow<List<Album>>
    fun observeArtistTracks(artistId: String): Flow<List<Track>>
    fun observePlaylist(playlistId: String): Flow<Playlist?>
    fun observePlaylistTracks(playlistId: String): Flow<List<Track>>

    suspend fun getRandomTracks(
        limit: Int,
        downloadedOnly: Boolean = false,
        excludeTrackIds: Set<String> = emptySet(),
    ): List<Track>

    suspend fun getLibraryTracksForItems(
        includeFavorites: Boolean = false,
        includeDownloaded: Boolean = false,
        playlistIds: Set<String> = emptySet(),
        albumIds: Set<String> = emptySet(),
        artistIds: Set<String> = emptySet(),
        downloadedOnly: Boolean = false,
    ): List<Track>

    /** Resolves album tracks locally, or fetches them from Jellyfin when needed for playback. */
    suspend fun getPlayableTracksForAlbum(albumId: String): List<Track> = emptyList()

    /** Resolves playlist tracks locally, or fetches them from Jellyfin when needed for playback. */
    suspend fun getPlayableTracksForPlaylist(playlistId: String): List<Track> = emptyList()

    suspend fun getInstantMix(
        seedKind: InstantMixSeedKind,
        seedId: String? = null,
        genreName: String? = null,
        limit: Int = 50,
    ): InstantMixResult

    suspend fun syncLibrary(): AppResult<Unit>
    suspend fun syncQuick(force: Boolean = false): AppResult<Unit> = syncLibrary()
    suspend fun syncPlaylistsOnly(): AppResult<Unit> = syncQuick(force = true)
    suspend fun syncPlaylistTracks(playlistId: String): AppResult<Unit>
    fun markPlaylistDeletedLocally(playlistId: String) = Unit
    fun clearLocalPlaylistDeletion(playlistId: String) = Unit
    suspend fun search(query: String): AppResult<SearchResults>
}

@Singleton
class JellyfinLibraryRepository @Inject constructor(
    private val clientProvider: JellyfinClientProvider,
    private val networkMonitor: NetworkMonitor,
    private val wireGuardTunnelManager: WireGuardTunnelManager,
    private val authSessionStore: AuthSessionStore,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val syncRepository: SyncRepository,
    private val artworkUrlBuilder: JellyfinArtworkUrlBuilder,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val playlistDao: PlaylistDao,
    private val downloadDao: DownloadDao,
    private val lyricsCacheDao: LyricsCacheDao,
    private val lyricsRepository: LyricsRepository,
    private val mediaStoreReconciler: MediaStoreReconciler,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : LibraryRepository {

    private val syncMutex = Mutex()
    private val _isSyncing = MutableStateFlow(false)
    override val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastFullSyncTimeMs = MutableStateFlow(0L)
    override val lastFullSyncTimeMs: StateFlow<Long> = _lastFullSyncTimeMs.asStateFlow()

    @Volatile
    private var lastQuickSyncAtMs: Long = 0L

    private val recentlyDeletedPlaylistTimestamps = ConcurrentHashMap<String, Long>()

    private val downloadsByTrackId: Flow<Map<String, DownloadRecordEntity>> =
        downloadDao.observeAllRecords().map { list -> list.associateBy { it.trackId } }

    override fun observeRecentlyAddedAlbums(limit: Int): Flow<List<Album>> =
        albumDao.observeRecentlyAdded(limit).map { albums ->
            albums.map { it.toDomain(artworkUrlBuilder.buildItemImageUrl(it.id, it.primaryImageTag)) }
        }

    override fun observeRecentlyPlayedTracks(limit: Int): Flow<List<Track>> =
        combine(trackDao.observeRecentlyPlayed(limit), downloadsByTrackId) { tracks, downloads ->
            tracks.map { entity ->
                entity.toDomain(
                    artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                    downloadRecord = downloads[entity.id],
                )
            }
        }

    override fun observeFavoriteTracks(): Flow<List<Track>> =
        combine(trackDao.observeFavorites(), downloadsByTrackId) { tracks, downloads ->
            tracks.map { entity ->
                entity.toDomain(
                    artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                    downloadRecord = downloads[entity.id],
                )
            }
        }

    override fun observeAllAlbums(): Flow<List<Album>> =
        albumDao.observeAll().map { albums ->
            albums.map { it.toDomain(artworkUrlBuilder.buildItemImageUrl(it.id, it.primaryImageTag)) }
        }

    override fun observeAllArtists(): Flow<List<Artist>> =
        artistDao.observeAll().map { artists ->
            artists.map { it.toDomain(artworkUrlBuilder.buildItemImageUrl(it.id, it.primaryImageTag)) }
        }

    override fun observeAllTracks(): Flow<List<Track>> =
        combine(trackDao.observeAll(), downloadsByTrackId) { tracks, downloads ->
            tracks.map { entity ->
                entity.toDomain(
                    artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                    downloadRecord = downloads[entity.id],
                )
            }
        }

    override fun observeAllPlaylists(): Flow<List<Playlist>> =
        playlistDao.observeAll().map { playlists ->
            playlists.map { it.toDomain(artworkUrlBuilder.buildItemImageUrl(it.id, it.primaryImageTag)) }
        }

    override fun observeDownloadedTracks(): Flow<List<Track>> =
        combine(
            trackDao.observeAll(),
            downloadDao.observeByStatus(DownloadStatus.COMPLETED),
        ) { tracks, downloads ->
            val completedById = downloads.associateBy { it.trackId }
            tracks.mapNotNull { entity ->
                val record = completedById[entity.id] ?: return@mapNotNull null
                entity.toDomain(
                    artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                    downloadRecord = record,
                )
            }
        }

    override fun observeAlbum(albumId: String): Flow<Album?> =
        albumDao.observeById(albumId).map { entity ->
            entity?.toDomain(
                artworkUrlBuilder.buildItemImageUrl(
                    itemId = entity.id,
                    imageTag = entity.primaryImageTag,
                    maxWidth = JellyfinArtworkUrlBuilder.LARGE_MAX_WIDTH,
                ),
            )
        }

    override fun observeAlbumTracks(albumId: String): Flow<List<Track>> =
        combine(trackDao.observeByAlbum(albumId), downloadsByTrackId) { tracks, downloads ->
            tracks.map { entity ->
                entity.toDomain(
                    artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                    downloadRecord = downloads[entity.id],
                )
            }
        }

    override fun observeArtist(artistId: String): Flow<Artist?> =
        artistDao.observeById(artistId).map { entity ->
            entity?.toDomain(
                artworkUrlBuilder.buildItemImageUrl(
                    itemId = entity.id,
                    imageTag = entity.primaryImageTag,
                    maxWidth = JellyfinArtworkUrlBuilder.LARGE_MAX_WIDTH,
                ),
            )
        }

    override fun observeArtistAlbums(artistId: String): Flow<List<Album>> =
        albumDao.observeByArtist(artistId).map { albums ->
            albums.map { it.toDomain(artworkUrlBuilder.buildItemImageUrl(it.id, it.primaryImageTag)) }
        }

    override fun observeArtistTracks(artistId: String): Flow<List<Track>> =
        combine(trackDao.observeByArtist(artistId), downloadsByTrackId) { tracks, downloads ->
            tracks.map { entity ->
                entity.toDomain(
                    artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                    downloadRecord = downloads[entity.id],
                )
            }
        }

    override fun observePlaylist(playlistId: String): Flow<Playlist?> =
        playlistDao.observeById(playlistId).map { entity ->
            entity?.toDomain(
                artworkUrlBuilder.buildItemImageUrl(
                    itemId = entity.id,
                    imageTag = entity.primaryImageTag,
                    maxWidth = JellyfinArtworkUrlBuilder.LARGE_MAX_WIDTH,
                ),
            )
        }

    override fun observePlaylistTracks(playlistId: String): Flow<List<Track>> =
        combine(playlistDao.observeTracksForPlaylist(playlistId), downloadsByTrackId) { tracks, downloads ->
            tracks.map { entity ->
                entity.toDomain(
                    artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                    downloadRecord = downloads[entity.id],
                )
            }
        }

    override suspend fun getRandomTracks(
        limit: Int,
        downloadedOnly: Boolean,
        excludeTrackIds: Set<String>,
    ): List<Track> = withContext(ioDispatcher) {
        if (limit <= 0) return@withContext emptyList()
        val fetchLimit = (limit + excludeTrackIds.size.coerceAtMost(MAX_EXCLUDE_OVERSAMPLE))
            .coerceAtLeast(limit)
        val rawEntities = if (downloadedOnly) {
            trackDao.getRandomDownloadedTracks(fetchLimit)
        } else {
            trackDao.getRandomTracks(fetchLimit)
        }
        val filtered = if (excludeTrackIds.isEmpty()) {
            rawEntities.take(limit)
        } else {
            rawEntities.filterNot { it.id in excludeTrackIds }.take(limit)
        }
        if (filtered.isEmpty()) return@withContext emptyList()

        val completedDownloads = downloadDao.getCompletedRecords().associateBy { it.trackId }
        filtered.map { entity ->
            entity.toDomain(
                artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                downloadRecord = completedDownloads[entity.id],
            )
        }
    }

    override suspend fun getLibraryTracksForItems(
        includeFavorites: Boolean,
        includeDownloaded: Boolean,
        playlistIds: Set<String>,
        albumIds: Set<String>,
        artistIds: Set<String>,
        downloadedOnly: Boolean,
    ): List<Track> = withContext(ioDispatcher) {
        if (!includeFavorites &&
            !includeDownloaded &&
            playlistIds.isEmpty() &&
            albumIds.isEmpty() &&
            artistIds.isEmpty()
        ) {
            return@withContext emptyList()
        }

        val collected = LinkedHashMap<String, com.musicplayer.core.database.entity.TrackEntity>()
        if (includeDownloaded) {
            trackDao.getDownloadedTracksSnapshot().forEach { collected.putIfAbsent(it.id, it) }
        }
        if (includeFavorites) {
            trackDao.getFavoritesSnapshot().forEach { collected.putIfAbsent(it.id, it) }
        }
        if (playlistIds.isNotEmpty()) {
            val playlistIdList = playlistIds.toList()
            if (!downloadedOnly) {
                val syncedIds = playlistIdList.chunked(SQLITE_IN_CHUNK_SIZE)
                    .flatMap { playlistDao.getSyncedPlaylistIds(it) }
                    .toSet()
                val unsyncedIds = playlistIdList.filterNot { it in syncedIds }
                for (playlistId in unsyncedIds) {
                    val entity = playlistDao.getByIdSnapshot(playlistId)
                    if (entity != null && entity.trackCount > 0) {
                        syncPlaylistTracks(playlistId)
                    }
                }
            }
            playlistIdList.chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
                playlistDao.getTracksForPlaylists(chunk).forEach { collected.putIfAbsent(it.id, it) }
            }
        }
        if (albumIds.isNotEmpty()) {
            albumIds.toList().chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
                trackDao.getByAlbums(chunk).forEach { collected.putIfAbsent(it.id, it) }
            }
        }
        if (artistIds.isNotEmpty()) {
            for (artistId in artistIds) {
                trackDao.getByArtist(artistId).forEach { collected.putIfAbsent(it.id, it) }
            }
        }
        if (collected.isEmpty()) return@withContext emptyList()

        val completedDownloads = downloadDao.getCompletedRecords().associateBy { it.trackId }
        collected.values.mapNotNull { entity ->
            val downloadRecord = completedDownloads[entity.id]
            if (downloadedOnly && (downloadRecord == null || downloadRecord.mediaStoreUri.isNullOrBlank())) {
                return@mapNotNull null
            }
            entity.toDomain(
                artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                downloadRecord = downloadRecord,
            )
        }
    }

    override suspend fun getPlayableTracksForAlbum(albumId: String): List<Track> =
        withContext(ioDispatcher) {
            val localEntities = trackDao.getByAlbum(albumId)
            val completedDownloads = downloadDao.getCompletedRecords().associateBy { it.trackId }
            if (localEntities.isNotEmpty()) {
                return@withContext localEntities.map { entity ->
                    entity.toDomain(
                        artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                        downloadRecord = completedDownloads[entity.id],
                    )
                }
            }

            val prefs = preferencesDataStore.userPreferences.first()
            val offline = prefs.offlineModeEnabled || !networkMonitor.networkState.value.isConnected
            if (offline) return@withContext emptyList()
            val session = authSessionStore.getSession() ?: return@withContext emptyList()
            val userUuid = runCatching { UUID.fromString(session.userId) }.getOrNull()
                ?: return@withContext emptyList()
            val albumUuid = runCatching { UUID.fromString(albumId) }.getOrNull()
                ?: return@withContext emptyList()

            try {
                wireGuardTunnelManager.awaitRoutingSettled(WG_ROUTE_AWAIT_MS)
                val api = clientProvider.getClient()
                val items = api.itemsApi.getItems(
                    userId = userUuid,
                    albumIds = listOf(albumUuid),
                    recursive = true,
                    includeItemTypes = listOf(BaseItemKind.AUDIO),
                    fields = listOf(
                        ItemFields.MEDIA_SOURCES,
                        ItemFields.DATE_CREATED,
                        ItemFields.GENRES,
                    ),
                    limit = 200,
                ).content.items.orEmpty()
                items.map(JellyfinMappers::toTrackEntity)
                    .map { entity ->
                        entity.toDomain(
                            artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                            downloadRecord = completedDownloads[entity.id],
                        )
                    }
                    .sortedWith(
                        compareBy<Track>(
                            { it.discNumber ?: 1 },
                            { it.trackNumber ?: 0 },
                            { it.title.lowercase() },
                        ),
                    )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                emptyList()
            }
        }

    override suspend fun getPlayableTracksForPlaylist(playlistId: String): List<Track> =
        withContext(ioDispatcher) {
            val normalizedId = PlaylistFolderCodec.normalizeJellyfinId(playlistId)
            val completedDownloads = downloadDao.getCompletedRecords().associateBy { it.trackId }
            val localEntities = playlistDao.getTracksForPlaylistOrdered(normalizedId)
            if (localEntities.isNotEmpty()) {
                return@withContext localEntities.map { entity ->
                    entity.toDomain(
                        artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                        downloadRecord = completedDownloads[entity.id],
                    )
                }
            }

            val prefs = preferencesDataStore.userPreferences.first()
            val offline = prefs.offlineModeEnabled || !networkMonitor.networkState.value.isConnected
            if (offline) return@withContext emptyList()
            val session = authSessionStore.getSession() ?: return@withContext emptyList()
            val userUuid = runCatching { UUID.fromString(session.userId) }.getOrNull()
                ?: return@withContext emptyList()
            val playlistUuid = runCatching { UUID.fromString(normalizedId) }.getOrNull()
                ?: return@withContext emptyList()

            try {
                wireGuardTunnelManager.awaitRoutingSettled(WG_ROUTE_AWAIT_MS)
                val api = clientProvider.getClient()
                val items = api.playlistsApi.getPlaylistItems(
                    playlistId = playlistUuid,
                    userId = userUuid,
                    fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.GENRES),
                ).content.items.orEmpty()
                items.map(JellyfinMappers::toTrackEntity)
                    .map { entity ->
                        entity.toDomain(
                            artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                            downloadRecord = completedDownloads[entity.id],
                        )
                    }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                emptyList()
            }
        }

    override suspend fun getInstantMix(
        seedKind: InstantMixSeedKind,
        seedId: String?,
        genreName: String?,
        limit: Int,
    ): InstantMixResult = withContext(ioDispatcher) {
        if (limit <= 0) return@withContext InstantMixResult(emptyList(), fromJellyfinServer = false)
        val prefs = preferencesDataStore.userPreferences.first()
        val offline = prefs.offlineModeEnabled || !networkMonitor.networkState.value.isConnected
        val completedDownloads = downloadDao.getCompletedRecords().associateBy { it.trackId }

        if (!offline) {
            val session = authSessionStore.getSession()
            val userUuid = session?.userId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            val seedUuid = seedId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (userUuid != null) {
                try {
                    val api = clientProvider.getClient()
                    val fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.GENRES)
                    val dtos = when (seedKind) {
                        InstantMixSeedKind.TRACK -> seedUuid?.let { id ->
                            api.instantMixApi.getInstantMixFromSong(
                                itemId = id,
                                userId = userUuid,
                                limit = limit,
                                fields = fields,
                            ).content.items
                        }

                        InstantMixSeedKind.ALBUM -> seedUuid?.let { id ->
                            api.instantMixApi.getInstantMixFromAlbum(
                                itemId = id,
                                userId = userUuid,
                                limit = limit,
                                fields = fields,
                            ).content.items
                        }

                        InstantMixSeedKind.ARTIST -> seedUuid?.let { id ->
                            api.instantMixApi.getInstantMixFromArtists(
                                itemId = id,
                                userId = userUuid,
                                limit = limit,
                                fields = fields,
                            ).content.items
                        }

                        InstantMixSeedKind.PLAYLIST -> seedUuid?.let { id ->
                            api.instantMixApi.getInstantMixFromPlaylist(
                                itemId = id,
                                userId = userUuid,
                                limit = limit,
                                fields = fields,
                            ).content.items
                        }

                        InstantMixSeedKind.GENRE -> genreName?.trim()?.takeIf { it.isNotEmpty() }?.let { genre ->
                            api.instantMixApi.getInstantMixFromMusicGenreByName(
                                name = genre,
                                userId = userUuid,
                                limit = limit,
                                fields = fields,
                            ).content.items
                        }
                    }.orEmpty()

                    val mapped = dtos
                        .filter { it.type == BaseItemKind.AUDIO }
                        .map { dto ->
                            val entity = JellyfinMappers.toTrackEntity(dto)
                            entity.toDomain(
                                artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                                downloadRecord = completedDownloads[entity.id],
                            )
                        }
                        .distinctBy { it.id }

                    if (mapped.isNotEmpty()) {
                        return@withContext InstantMixResult(
                            tracks = mapped.take(limit),
                            fromJellyfinServer = true,
                        )
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    // Fall back cleanly to the local Room mix engine below
                }
            }
        }

        val allLocal = trackDao.getAllSnapshot().map { entity ->
            entity.toDomain(
                artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                downloadRecord = completedDownloads[entity.id],
            )
        }
        val pool = if (offline) {
            allLocal.filter { it.isDownloaded }.ifEmpty { allLocal }
        } else {
            allLocal
        }
        val localTracks = buildLocalInstantMix(
            pool = pool,
            seedKind = seedKind,
            seedId = seedId,
            genreName = genreName,
            limit = limit,
        )
        InstantMixResult(tracks = localTracks, fromJellyfinServer = false)
    }

    private fun buildLocalInstantMix(
        pool: List<Track>,
        seedKind: InstantMixSeedKind,
        seedId: String?,
        genreName: String?,
        limit: Int,
    ): List<Track> {
        if (pool.isEmpty()) return emptyList()
        val targetGenres: Set<String>
        val seedArtistIds: Set<String>
        val seedDecade: Int?

        when (seedKind) {
            InstantMixSeedKind.GENRE -> {
                targetGenres = setOfNotNull(genreName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() })
                seedArtistIds = emptySet()
                seedDecade = null
            }

            InstantMixSeedKind.ARTIST -> {
                val artistTracks = pool.filter { track ->
                    track.artistId == seedId || track.resolvedArtists.any { it.id == seedId }
                }
                targetGenres = artistTracks.flatMap { it.genres }.map { it.lowercase() }.toSet()
                seedArtistIds = setOfNotNull(seedId)
                seedDecade = artistTracks.mapNotNull { it.year }.firstOrNull()?.let { (it / 10) * 10 }
            }

            InstantMixSeedKind.ALBUM -> {
                val albumTracks = pool.filter { it.albumId == seedId }
                targetGenres = albumTracks.flatMap { it.genres }.map { it.lowercase() }.toSet()
                seedArtistIds = albumTracks.mapNotNull { it.artistId }.toSet()
                seedDecade = albumTracks.mapNotNull { it.year }.firstOrNull()?.let { (it / 10) * 10 }
            }

            InstantMixSeedKind.TRACK -> {
                val seedTrack = pool.firstOrNull { it.id == seedId }
                targetGenres = seedTrack?.genres.orEmpty().map { it.lowercase() }.toSet()
                seedArtistIds = seedTrack?.resolvedArtists.orEmpty().map { it.id }.toSet()
                seedDecade = seedTrack?.year?.let { (it / 10) * 10 }
            }

            InstantMixSeedKind.PLAYLIST -> {
                targetGenres = emptySet()
                seedArtistIds = emptySet()
                seedDecade = null
            }
        }

        val primary = mutableListOf<Track>()
        val secondary = mutableListOf<Track>()
        val remainder = mutableListOf<Track>()

        for (track in pool) {
            val matchesGenre = targetGenres.isNotEmpty() &&
                track.genres.any { it.lowercase() in targetGenres }
            val matchesArtist = seedArtistIds.isNotEmpty() &&
                (track.artistId in seedArtistIds || track.resolvedArtists.any { it.id in seedArtistIds })
            val matchesDecade = seedDecade != null && track.year != null &&
                (track.year / 10) * 10 == seedDecade

            when {
                matchesGenre || matchesArtist -> primary += track
                matchesDecade || track.isFavorite || track.playCount > 0 -> secondary += track
                else -> remainder += track
            }
        }

        val picked = LinkedHashMap<String, Track>(limit)
        fun append(source: List<Track>, maxCount: Int) {
            for (track in source.shuffled()) {
                if (picked.size >= limit || picked.size >= maxCount) break
                picked.putIfAbsent(track.id, track)
            }
        }

        if (seedKind == InstantMixSeedKind.GENRE && primary.isNotEmpty()) {
            append(primary, limit)
            if (picked.size < limit) append(secondary, limit)
        } else {
            val primaryCap = (limit * 0.7f).toInt().coerceAtLeast(1)
            append(primary, primaryCap)
            append(secondary, limit)
            append(remainder, limit)
        }
        return picked.values.toList()
    }

    override fun markPlaylistDeletedLocally(playlistId: String) {
        val normalized = PlaylistFolderCodec.normalizeJellyfinId(playlistId)
        recentlyDeletedPlaylistTimestamps[normalized] = System.currentTimeMillis()
    }

    override fun clearLocalPlaylistDeletion(playlistId: String) {
        val normalized = PlaylistFolderCodec.normalizeJellyfinId(playlistId)
        recentlyDeletedPlaylistTimestamps.remove(normalized)
    }

    override suspend fun syncQuick(force: Boolean): AppResult<Unit> = withContext(ioDispatcher) {
        val prefs = preferencesDataStore.userPreferences.first()
        if (prefs.offlineModeEnabled || !networkMonitor.currentNetworkState().isConnected) {
            return@withContext AppResult.Error(AppError.Network("Offline mode — using cached library"))
        }

        val session = authSessionStore.getSession()
            ?: return@withContext AppResult.Error(AppError.Unauthorized("Not signed in"))
        val userUuid = runCatching { UUID.fromString(session.userId) }.getOrNull()
            ?: return@withContext AppResult.Error(AppError.Unauthorized("Invalid user session"))

        if (!force && (System.currentTimeMillis() - lastQuickSyncAtMs) < QUICK_SYNC_COOLDOWN_MS) {
            return@withContext AppResult.Success(Unit)
        }

        syncMutex.withLock {
            if (!force && (System.currentTimeMillis() - lastQuickSyncAtMs) < QUICK_SYNC_COOLDOWN_MS) {
                return@withLock AppResult.Success(Unit)
            }
            _isSyncing.value = true
            try {
                wireGuardTunnelManager.awaitRoutingSettled(WG_ROUTE_AWAIT_MS)
                // Always push queued local mutations before pulling so edits/deletes aren't clobbered.
                syncRepository.flushPendingSyncActions()

                val api = clientProvider.getClient()
                val parentIds = resolveParentIds(prefs.selectedMusicLibraryIds)
                val pendingCount = syncRepository.observePendingSyncCount().first()

                coroutineScope {
                    val playlistsJob = async { syncPlaylists(api, userUuid) }
                    val recentAlbumsJob = async { syncRecentAlbums(api, userUuid, parentIds) }
                    val favoritesAndRecentJob = async {
                        syncFavoritesAndRecentTracks(
                            api = api,
                            userId = userUuid,
                            parentIds = parentIds,
                            reconcileUnfavorited = pendingCount == 0,
                        )
                    }
                    playlistsJob.await()
                    recentAlbumsJob.await()
                    favoritesAndRecentJob.await()
                }
                lastQuickSyncAtMs = System.currentTimeMillis()
                AppResult.Success(Unit)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (io: IOException) {
                AppResult.Error(AppError.Network("Could not sync library while offline", io))
            } catch (t: Throwable) {
                AppResult.Error(AppError.Unknown(t.message ?: "Failed to sync Jellyfin library", t))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    override suspend fun syncPlaylistsOnly(): AppResult<Unit> = withContext(ioDispatcher) {
        val prefs = preferencesDataStore.userPreferences.first()
        if (prefs.offlineModeEnabled || !networkMonitor.currentNetworkState().isConnected) {
            return@withContext AppResult.Error(AppError.Network("Offline mode — using cached playlists"))
        }
        val session = authSessionStore.getSession()
            ?: return@withContext AppResult.Error(AppError.Unauthorized("Not signed in"))
        val userUuid = runCatching { UUID.fromString(session.userId) }.getOrNull()
            ?: return@withContext AppResult.Error(AppError.Unauthorized("Invalid user session"))

        syncMutex.withLock {
            try {
                wireGuardTunnelManager.awaitRoutingSettled(WG_ROUTE_AWAIT_MS)
                syncRepository.flushPendingSyncActions()
                syncPlaylists(clientProvider.getClient(), userUuid)
                AppResult.Success(Unit)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (io: IOException) {
                AppResult.Error(AppError.Network("Could not sync playlists", io))
            } catch (t: Throwable) {
                AppResult.Error(AppError.Unknown(t.message ?: "Failed to sync playlists", t))
            }
        }
    }

    override suspend fun syncLibrary(): AppResult<Unit> = withContext(ioDispatcher) {
        val prefs = preferencesDataStore.userPreferences.first()
        if (prefs.offlineModeEnabled || !networkMonitor.currentNetworkState().isConnected) {
            return@withContext AppResult.Error(AppError.Network("Offline mode — using cached library"))
        }

        val session = authSessionStore.getSession()
            ?: return@withContext AppResult.Error(AppError.Unauthorized("Not signed in"))

        val userUuid = runCatching { UUID.fromString(session.userId) }.getOrNull()
            ?: return@withContext AppResult.Error(AppError.Unauthorized("Invalid user session"))

        val parentIds = resolveParentIds(prefs.selectedMusicLibraryIds)

        syncMutex.withLock {
            _isSyncing.value = true
            try {
                wireGuardTunnelManager.awaitRoutingSettled(WG_ROUTE_AWAIT_MS)
                // Always flush local outbox before pulling authoritative server state.
                syncRepository.flushPendingSyncActions()

                val api = clientProvider.getClient()

                // Sync playlists FIRST so playlist creates/renames/deletes converge immediately
                // even on slow mobile networks before full catalog paging finishes.
                syncPlaylists(api, userUuid)

                val seenArtistIds = LinkedHashSet<String>()
                val seenAlbumIds = LinkedHashSet<String>()
                val seenTrackIds = LinkedHashSet<String>()

                for (parentId in parentIds) {
                    val (artistsForParent, albumsForParent) = coroutineScope {
                        val artistsDeferred = async { syncArtists(api, userUuid, parentId) }
                        val albumsDeferred = async { syncAlbums(api, userUuid, parentId) }
                        artistsDeferred.await() to albumsDeferred.await()
                    }
                    seenArtistIds.addAll(artistsForParent)
                    seenAlbumIds.addAll(albumsForParent)

                    val tracksForParent = syncTracks(api, userUuid, parentId)
                    seenTrackIds.addAll(tracksForParent)
                }

                // Authoritative stale-row pruning: remove artists, albums, and non-downloaded
                // tracks that were deleted on the Jellyfin server.
                artistDao.pruneStaleArtists(seenArtistIds)
                albumDao.pruneStaleAlbums(seenAlbumIds)
                val protectedDownloadedTrackIds = downloadDao.getCompletedRecords()
                    .mapTo(HashSet()) { it.trackId }
                trackDao.pruneStaleTracks(
                    validIds = seenTrackIds,
                    protectedIds = protectedDownloadedTrackIds,
                )

                val now = System.currentTimeMillis()
                _lastFullSyncTimeMs.value = now
                lastQuickSyncAtMs = now

                // Now that the catalog is authoritative, reconcile/shared-Music import can run
                // safely without duplicating the whole library as local-only tracks.
                mediaStoreReconciler.onLibrarySyncCompleted()
                try {
                    mediaStoreReconciler.reconcile(forceLocalScan = true)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    // Local import is best-effort; a failed scan must not fail the catalog sync.
                }

                AppResult.Success(Unit)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (io: IOException) {
                AppResult.Error(AppError.Network("Could not sync library while offline", io))
            } catch (t: Throwable) {
                AppResult.Error(AppError.Unknown(t.message ?: "Failed to sync Jellyfin library", t))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    private fun resolveParentIds(selectedLibraries: Set<String>): List<UUID?> =
        if (selectedLibraries.isEmpty()) {
            listOf(null)
        } else {
            selectedLibraries.mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }
                .ifEmpty { listOf(null) }
        }

    override suspend fun syncPlaylistTracks(playlistId: String): AppResult<Unit> =
        withContext(ioDispatcher) {
            val prefs = preferencesDataStore.userPreferences.first()
            if (prefs.offlineModeEnabled || !networkMonitor.currentNetworkState().isConnected) {
                return@withContext AppResult.Success(Unit)
            }
            val session = authSessionStore.getSession()
                ?: return@withContext AppResult.Error(AppError.Unauthorized("Not signed in"))
            val userUuid = runCatching { UUID.fromString(session.userId) }.getOrNull()
            val normalizedPlaylistId = PlaylistFolderCodec.normalizeJellyfinId(playlistId)
            val playlistUuid = runCatching { UUID.fromString(normalizedPlaylistId) }.getOrNull()
                ?: return@withContext AppResult.Error(AppError.Validation("Invalid playlist ID"))

            try {
                wireGuardTunnelManager.awaitRoutingSettled(WG_ROUTE_AWAIT_MS)
                val api = clientProvider.getClient()
                val items = api.playlistsApi.getPlaylistItems(
                    playlistId = playlistUuid,
                    userId = userUuid,
                    fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.GENRES),
                ).content.items.orEmpty()

                val trackEntities = items.map(JellyfinMappers::toTrackEntity)
                val crossRefs = items.mapIndexed { index, dto ->
                    PlaylistTrackCrossRef(
                        playlistId = normalizedPlaylistId,
                        trackId = dto.id.toString(),
                        playlistItemId = dto.playlistItemId ?: "${dto.id}_$index",
                        position = index,
                    )
                }
                trackDao.upsertAll(trackEntities)
                playlistDao.replacePlaylistTracks(normalizedPlaylistId, crossRefs)
                AppResult.Success(Unit)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (status: InvalidStatusException) {
                if (status.status == 404) {
                    // Playlist was deleted on Jellyfin (e.g., via Web UI) — remove stale local row immediately
                    playlistDao.deletePlaylistAndRefs(normalizedPlaylistId)
                    AppResult.Error(AppError.NotFound("Playlist no longer exists on Jellyfin"))
                } else {
                    AppResult.Error(
                        AppError.Server(
                            statusCode = status.status,
                            message = "Unable to refresh playlist (HTTP ${status.status})",
                        ),
                    )
                }
            } catch (io: IOException) {
                AppResult.Error(AppError.Network("Unable to refresh playlist tracks", io))
            } catch (t: Throwable) {
                AppResult.Error(AppError.Unknown(t.message ?: "Failed to load playlist tracks", t))
            }
        }

    override suspend fun search(query: String): AppResult<SearchResults> =
        withContext(ioDispatcher) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                return@withContext AppResult.Success(SearchResults())
            }

            val prefs = preferencesDataStore.userPreferences.first()
            val offline = prefs.offlineModeEnabled || !networkMonitor.networkState.value.isConnected
            val allTrackEntities = trackDao.getAllSnapshot()
            val localResults = searchLocal(
                query = trimmed,
                allTrackEntities = allTrackEntities,
                isOfflineFallback = offline,
            )
            if (offline) {
                return@withContext AppResult.Success(localResults)
            }

            val localTotalHits = localResults.tracks.size +
                localResults.albums.size +
                localResults.artists.size +
                localResults.playlists.size +
                localResults.lyricMatches.size
            if (allTrackEntities.isNotEmpty() && localTotalHits >= 5) {
                return@withContext AppResult.Success(localResults)
            }

            val session = authSessionStore.getSession()
                ?: return@withContext AppResult.Success(
                    searchLocal(
                        query = trimmed,
                        allTrackEntities = allTrackEntities,
                        isOfflineFallback = true,
                    ),
                )
            val userUuid = runCatching { UUID.fromString(session.userId) }.getOrNull()
                ?: return@withContext AppResult.Success(
                    searchLocal(
                        query = trimmed,
                        allTrackEntities = allTrackEntities,
                        isOfflineFallback = true,
                    ),
                )

            try {
                val api = clientProvider.getClient()
                val parentIds = resolveParentIds(prefs.selectedMusicLibraryIds)
                val includeItemTypes = listOf(
                    BaseItemKind.AUDIO,
                    BaseItemKind.MUSIC_ALBUM,
                    BaseItemKind.MUSIC_ARTIST,
                    BaseItemKind.PLAYLIST,
                )
                val fields = listOf(
                    ItemFields.MEDIA_SOURCES,
                    ItemFields.DATE_CREATED,
                    ItemFields.TAGS,
                    ItemFields.GENRES,
                )
                val response = mutableListOf<org.jellyfin.sdk.model.api.BaseItemDto>()
                if (parentIds.size == 1) {
                    response += api.itemsApi.getItems(
                        userId = userUuid,
                        parentId = parentIds.first(),
                        searchTerm = trimmed,
                        recursive = true,
                        includeItemTypes = includeItemTypes,
                        fields = fields,
                        limit = SEARCH_LIMIT,
                    ).content.items.orEmpty()
                } else {
                    for (parentId in parentIds) {
                        response += api.itemsApi.getItems(
                            userId = userUuid,
                            parentId = parentId,
                            searchTerm = trimmed,
                            recursive = true,
                            includeItemTypes = includeItemTypes,
                            fields = fields,
                            limit = SEARCH_LIMIT,
                        ).content.items.orEmpty()
                    }
                }

                val downloads = downloadsByTrackId.first()
                val remoteTracks = mutableListOf<Track>()
                val remoteAlbums = mutableListOf<Album>()
                val remoteArtists = mutableListOf<Artist>()
                val remotePlaylists = mutableListOf<Playlist>()

                response.forEach { dto ->
                    when (dto.type) {
                        BaseItemKind.AUDIO -> {
                            val entity = JellyfinMappers.toTrackEntity(dto)
                            remoteTracks += entity.toDomain(
                                artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                                downloadRecord = downloads[entity.id],
                            )
                        }

                        BaseItemKind.MUSIC_ALBUM -> {
                            val entity = JellyfinMappers.toAlbumEntity(dto)
                            remoteAlbums += entity.toDomain(
                                artworkUrlBuilder.buildItemImageUrl(entity.id, entity.primaryImageTag),
                            )
                        }

                        BaseItemKind.MUSIC_ARTIST -> {
                            val entity = JellyfinMappers.toArtistEntity(dto)
                            remoteArtists += entity.toDomain(
                                artworkUrlBuilder.buildItemImageUrl(entity.id, entity.primaryImageTag),
                            )
                        }

                        BaseItemKind.PLAYLIST -> {
                            val entity = JellyfinMappers.toPlaylistEntity(dto)
                            remotePlaylists += entity.toDomain(
                                artworkUrlBuilder.buildItemImageUrl(entity.id, entity.primaryImageTag),
                            )
                        }

                        else -> Unit
                    }
                }

                // Local fuzzy/lyrics results stay first; remote-only items are appended unseen.
                val knownTrackIds = localResults.tracks.mapTo(HashSet()) { it.id }
                allTrackEntities.mapTo(knownTrackIds) { it.id }
                val knownAlbumIds = localResults.albums.mapTo(HashSet()) { it.id }
                val knownArtistIds = localResults.artists.mapTo(HashSet()) { it.id }
                val knownPlaylistIds = localResults.playlists.mapTo(HashSet()) { it.id }
                val mergedTracks = localResults.tracks + remoteTracks.filterNot {
                    it.id in knownTrackIds
                }
                val mergedAlbums = localResults.albums + remoteAlbums.filterNot {
                    it.id in knownAlbumIds
                }
                val mergedArtists = localResults.artists + remoteArtists.filterNot {
                    it.id in knownArtistIds
                }
                val mergedPlaylists = localResults.playlists + remotePlaylists.filterNot {
                    it.id in knownPlaylistIds
                }
                val mergedTopResult = localResults.topResult
                    ?: mergedTracks.firstOrNull()?.let { SearchTopResult.TrackResult(it) }
                    ?: mergedAlbums.firstOrNull()?.let { SearchTopResult.AlbumResult(it) }
                    ?: mergedArtists.firstOrNull()?.let { SearchTopResult.ArtistResult(it) }
                    ?: mergedPlaylists.firstOrNull()?.let { SearchTopResult.PlaylistResult(it) }

                AppResult.Success(
                    localResults.copy(
                        tracks = mergedTracks,
                        albums = mergedAlbums,
                        artists = mergedArtists,
                        playlists = mergedPlaylists,
                        isOfflineFallback = false,
                        topResult = mergedTopResult,
                    ),
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                AppResult.Success(
                    searchLocal(
                        query = trimmed,
                        allTrackEntities = allTrackEntities,
                        isOfflineFallback = true,
                    ),
                )
            }
        }

    private suspend fun searchLocal(
        query: String,
        allTrackEntities: List<com.musicplayer.core.database.entity.TrackEntity>,
        isOfflineFallback: Boolean,
    ): SearchResults {
        val downloads = downloadsByTrackId.first()
        val tracks = allTrackEntities.map { entity ->
            entity.toDomain(
                artworkUrl = artworkUrlBuilder.buildTrackArtworkUrl(entity),
                downloadRecord = downloads[entity.id],
            )
        }
        val albums = albumDao.observeAll().first().map { entity ->
            entity.toDomain(artworkUrlBuilder.buildItemImageUrl(entity.id, entity.primaryImageTag))
        }
        val artists = ArtistAlbumCountResolver.resolve(
            artists = artistDao.observeAll().first().map { entity ->
                entity.toDomain(artworkUrlBuilder.buildItemImageUrl(entity.id, entity.primaryImageTag))
            },
            albums = albums,
        )
        val playlists = playlistDao.observeAll().first().map { entity ->
            entity.toDomain(artworkUrlBuilder.buildItemImageUrl(entity.id, entity.primaryImageTag))
        }
        val lyricHits = try {
            lyricsRepository.backfillLegacyPlainText()
            val ftsQueries = SearchTextNormalizer.buildFtsQueries(query)
            val hitsById = LinkedHashMap<String, LyricsFtsHit>()
            for (ftsQuery in ftsQueries) {
                for (row in lyricsCacheDao.searchLyricsFts(ftsQuery, limit = 40)) {
                    val existing = hitsById[row.trackId]
                    if (existing == null || row.plainText.length > existing.plainText.length) {
                        hitsById[row.trackId] = LyricsFtsHit(
                            trackId = row.trackId,
                            plainText = row.plainText,
                        )
                    }
                }
            }
            hitsById.values.toList()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            emptyList()
        }
        return SmartSearchEngine.search(
            query = query,
            tracks = tracks,
            albums = albums,
            artists = artists,
            playlists = playlists,
            lyricHits = lyricHits,
            isOfflineFallback = isOfflineFallback,
        )
    }

    private suspend fun syncRecentAlbums(
        api: ApiClient,
        userId: UUID,
        parentIds: List<UUID?>,
    ) {
        for (parentId in parentIds) {
            val items = api.itemsApi.getItems(
                userId = userId,
                parentId = parentId,
                recursive = true,
                includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                fields = listOf(ItemFields.DATE_CREATED, ItemFields.GENRES),
                sortBy = listOf(ItemSortBy.DATE_CREATED),
                sortOrder = listOf(SortOrder.DESCENDING),
                limit = QUICK_SYNC_RECENT_LIMIT,
            ).content.items.orEmpty()
            if (items.isNotEmpty()) {
                albumDao.upsertAll(items.map(JellyfinMappers::toAlbumEntity))
            }
        }
    }

    private suspend fun syncFavoritesAndRecentTracks(
        api: ApiClient,
        userId: UUID,
        parentIds: List<UUID?>,
        reconcileUnfavorited: Boolean,
    ) {
        val remoteFavTrackIds = HashSet<String>()
        val remoteFavAlbumIds = HashSet<String>()
        val remoteFavArtistIds = HashSet<String>()

        for (parentId in parentIds) {
            var startIndex = 0
            while (true) {
                val result = api.itemsApi.getItems(
                    userId = userId,
                    parentId = parentId,
                    recursive = true,
                    includeItemTypes = listOf(
                        BaseItemKind.AUDIO,
                        BaseItemKind.MUSIC_ALBUM,
                        BaseItemKind.MUSIC_ARTIST,
                    ),
                    isFavorite = true,
                    fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.DATE_CREATED, ItemFields.GENRES),
                    startIndex = startIndex,
                    limit = PAGE_SIZE,
                ).content
                val items = result.items.orEmpty()
                val tracks = mutableListOf<com.musicplayer.core.database.entity.TrackEntity>()
                val albums = mutableListOf<com.musicplayer.core.database.entity.AlbumEntity>()
                val artists = mutableListOf<com.musicplayer.core.database.entity.ArtistEntity>()
                for (dto in items) {
                    when (dto.type) {
                        BaseItemKind.AUDIO -> {
                            val entity = JellyfinMappers.toTrackEntity(dto)
                            tracks += entity
                            remoteFavTrackIds += entity.id
                        }
                        BaseItemKind.MUSIC_ALBUM -> {
                            val entity = JellyfinMappers.toAlbumEntity(dto)
                            albums += entity
                            remoteFavAlbumIds += entity.id
                        }
                        BaseItemKind.MUSIC_ARTIST -> {
                            val entity = JellyfinMappers.toArtistEntity(dto)
                            artists += entity
                            remoteFavArtistIds += entity.id
                        }
                        else -> Unit
                    }
                }
                if (tracks.isNotEmpty()) trackDao.upsertAll(tracks)
                if (albums.isNotEmpty()) albumDao.upsertAll(albums)
                if (artists.isNotEmpty()) artistDao.upsertAll(artists)

                startIndex += items.size
                if (items.isEmpty() || startIndex >= result.totalRecordCount) break
            }

            // Refresh recently played tracks so cross-device plays appear quickly on Home
            val recentPlayed = api.itemsApi.getItems(
                userId = userId,
                parentId = parentId,
                recursive = true,
                includeItemTypes = listOf(BaseItemKind.AUDIO),
                fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.DATE_CREATED, ItemFields.GENRES),
                sortBy = listOf(ItemSortBy.DATE_PLAYED),
                sortOrder = listOf(SortOrder.DESCENDING),
                limit = QUICK_SYNC_RECENT_LIMIT,
            ).content.items.orEmpty()
            if (recentPlayed.isNotEmpty()) {
                trackDao.upsertAll(recentPlayed.map(JellyfinMappers::toTrackEntity))
            }
        }

        if (reconcileUnfavorited) {
            // Local-only favorites are never mirrored to Jellyfin and must stay untouched.
            val localTrackIds = trackDao.getLocalIds().toSet()
            val localAlbumIds = albumDao.getLocalIds().toSet()
            val localArtistIds = artistDao.getLocalIds().toSet()
            trackDao.getFavoriteIds()
                .filterNot { it in remoteFavTrackIds || it in localTrackIds }
                .forEach { id -> trackDao.setFavorite(id, false) }
            albumDao.getFavoriteIds()
                .filterNot { it in remoteFavAlbumIds || it in localAlbumIds }
                .forEach { id -> albumDao.setFavorite(id, false) }
            artistDao.getFavoriteIds()
                .filterNot { it in remoteFavArtistIds || it in localArtistIds }
                .forEach { id -> artistDao.setFavorite(id, false) }
        }
    }

    private suspend fun syncArtists(
        api: ApiClient,
        userId: UUID,
        parentId: UUID?,
    ): Set<String> {
        val seenIds = LinkedHashSet<String>()
        var startIndex = 0
        while (true) {
            val result = api.artistsApi.getAlbumArtists(
                userId = userId,
                parentId = parentId,
                startIndex = startIndex,
                limit = PAGE_SIZE,
            ).content
            val items = result.items.orEmpty()
            if (items.isNotEmpty()) {
                val entities = items.map(JellyfinMappers::toArtistEntity)
                artistDao.upsertAll(entities)
                entities.forEach { seenIds += it.id }
            }
            val total = result.totalRecordCount
            startIndex += items.size
            if (items.isEmpty() || startIndex >= total) break
        }
        return seenIds
    }

    private suspend fun syncAlbums(
        api: ApiClient,
        userId: UUID,
        parentId: UUID?,
    ): Set<String> {
        val seenIds = LinkedHashSet<String>()
        var startIndex = 0
        while (true) {
            val result = api.itemsApi.getItems(
                userId = userId,
                parentId = parentId,
                recursive = true,
                includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                fields = listOf(ItemFields.DATE_CREATED, ItemFields.GENRES),
                sortBy = listOf(ItemSortBy.DATE_CREATED),
                sortOrder = listOf(SortOrder.DESCENDING),
                startIndex = startIndex,
                limit = PAGE_SIZE,
            ).content
            val items = result.items.orEmpty()
            if (items.isNotEmpty()) {
                val entities = items.map(JellyfinMappers::toAlbumEntity)
                albumDao.upsertAll(entities)
                entities.forEach { seenIds += it.id }
            }
            val total = result.totalRecordCount
            startIndex += items.size
            if (items.isEmpty() || startIndex >= total) break
        }
        return seenIds
    }

    private suspend fun syncTracks(
        api: ApiClient,
        userId: UUID,
        parentId: UUID?,
    ): Set<String> {
        val seenIds = LinkedHashSet<String>()
        val firstPage = api.itemsApi.getItems(
            userId = userId,
            parentId = parentId,
            recursive = true,
            includeItemTypes = listOf(BaseItemKind.AUDIO),
            fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.DATE_CREATED, ItemFields.GENRES),
            startIndex = 0,
            limit = PAGE_SIZE,
        ).content
        val firstItems = firstPage.items.orEmpty()
        if (firstItems.isNotEmpty()) {
            val entities = firstItems.map(JellyfinMappers::toTrackEntity)
            trackDao.upsertAll(entities)
            entities.forEach { seenIds += it.id }
        }
        val total = firstPage.totalRecordCount
        if (firstItems.isEmpty() || firstItems.size >= total) {
            return seenIds
        }

        // Fetch remaining pages in small concurrent batches for much faster mobile/WireGuard syncs
        val remainingOffsets = generateSequence(firstItems.size) { it + PAGE_SIZE }
            .takeWhile { it < total }
            .toList()
        remainingOffsets.chunked(PARALLEL_TRACK_PAGE_BATCH).forEach { batch ->
            val batchEntities = coroutineScope {
                batch.map { offset ->
                    async {
                        val pageItems = api.itemsApi.getItems(
                            userId = userId,
                            parentId = parentId,
                            recursive = true,
                            includeItemTypes = listOf(BaseItemKind.AUDIO),
                            fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.DATE_CREATED, ItemFields.GENRES),
                            startIndex = offset,
                            limit = PAGE_SIZE,
                        ).content.items.orEmpty()
                        pageItems.map(JellyfinMappers::toTrackEntity)
                    }
                }.awaitAll().flatten()
            }
            if (batchEntities.isNotEmpty()) {
                trackDao.upsertAll(batchEntities)
                batchEntities.forEach { seenIds += it.id }
            }
        }
        return seenIds
    }

    private suspend fun syncPlaylists(
        api: ApiClient,
        userId: UUID,
    ) {
        val syncStartedAt = System.currentTimeMillis()
        // Expire old tombstones
        recentlyDeletedPlaylistTimestamps.entries.removeIf { (_, deletedAt) ->
            syncStartedAt - deletedAt > LOCAL_DELETE_TOMBSTONE_MS
        }

        val existingById = playlistDao.getAllSnapshot().associateBy { it.id }
        val allRemoteItems = mutableListOf<org.jellyfin.sdk.model.api.BaseItemDto>()
        var startIndex = 0
        while (true) {
            val result = api.itemsApi.getItems(
                userId = userId,
                recursive = true,
                includeItemTypes = listOf(BaseItemKind.PLAYLIST),
                fields = listOf(ItemFields.TAGS),
                startIndex = startIndex,
                limit = PAGE_SIZE,
            ).content
            val pageItems = result.items.orEmpty()
            allRemoteItems.addAll(pageItems)
            startIndex += pageItems.size
            if (pageItems.isEmpty() || startIndex >= result.totalRecordCount) break
        }

        val pendingDeletedIds = syncRepository.getPendingDeletedPlaylistIds()
        val entities = allRemoteItems.mapNotNull { dto ->
            val normalizedId = PlaylistFolderCodec.normalizeJellyfinId(dto.id.toString())
            val locallyDeletedAt = recentlyDeletedPlaylistTimestamps[normalizedId]
            val isLocallyTombstoned = locallyDeletedAt != null &&
                (System.currentTimeMillis() - locallyDeletedAt) <= LOCAL_DELETE_TOMBSTONE_MS
            if (normalizedId in pendingDeletedIds || isLocallyTombstoned) {
                return@mapNotNull null
            }
            val existing = existingById[normalizedId]
            JellyfinMappers.toPlaylistEntity(
                dto = dto,
                existingAutoSync = existing?.isAutoSyncDownloaded == true,
                existingDownloadQualityOverride = existing?.downloadQualityOverride,
                existingLastSyncedAt = existing?.lastSyncedAt,
            )
        }
        playlistDao.syncPlaylistsAuthoritative(entities)
    }

    companion object {
        private const val PAGE_SIZE = 500
        private const val PARALLEL_TRACK_PAGE_BATCH = 3
        private const val QUICK_SYNC_RECENT_LIMIT = 50
        private const val QUICK_SYNC_COOLDOWN_MS = 20_000L
        private const val LOCAL_DELETE_TOMBSTONE_MS = 60_000L
        private const val WG_ROUTE_AWAIT_MS = 4_000L
        private const val SEARCH_LIMIT = 60
        private const val MAX_EXCLUDE_OVERSAMPLE = 1_500
        private const val SQLITE_IN_CHUNK_SIZE = 500
    }
}
