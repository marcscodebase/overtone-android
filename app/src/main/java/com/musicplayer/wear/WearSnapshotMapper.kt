package com.musicplayer.wear

import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.PlaylistFolderCodec
import com.musicplayer.core.model.StreamQualitySelection
import com.musicplayer.core.model.Track
import com.musicplayer.feature.home.DaylistSlot
import com.musicplayer.feature.home.HomeDiscoveryEngine
import com.musicplayer.feature.home.QuickAccessKind
import com.musicplayer.feature.home.QuickAccessTarget
import com.musicplayer.feature.home.SmartMixType
import com.musicplayer.feature.library.LibraryCollectionSection
import com.musicplayer.feature.library.LibraryListBuilder
import com.musicplayer.feature.library.LibraryListItem
import com.musicplayer.feature.library.LibrarySort
import com.musicplayer.player.PlaybackState
import com.musicplayer.player.RepeatMode
import io.saier.overtone.wear.protocol.WearBrowseItem
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCatalogSnapshot
import io.saier.overtone.wear.protocol.WearHomeSnapshot
import io.saier.overtone.wear.protocol.WearLibrarySnapshot
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearPlaylistOption
import io.saier.overtone.wear.protocol.WearPlaylistPickerSnapshot
import io.saier.overtone.wear.protocol.WearRepeatMode
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearTrackItem

object WearSnapshotMapper {

    private const val MAX_WEAR_ITEMS_PER_SECTION = 40
    private const val MAX_RECENT_PLAYLISTS = 8

    fun toWearPlaybackState(
        state: PlaybackState,
        isFavoriteOverride: Boolean? = null,
        inAnyPlaylist: Boolean = false,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): WearPlaybackState {
        val track = state.currentTrack
        val qualityLabel = buildQualityLabel(track, state)
        return WearPlaybackState(
            trackId = track?.id,
            title = track?.title.orEmpty(),
            artistName = track?.artistName.orEmpty(),
            albumName = track?.albumName.orEmpty(),
            albumId = track?.albumId,
            isPlaying = state.isPlaying,
            isBuffering = state.isBuffering,
            positionMs = state.positionMs,
            durationMs = state.durationMs.takeIf { it > 0L } ?: (track?.durationMs ?: 0L),
            positionUpdatedAtEpochMs = nowEpochMs,
            isFavorite = isFavoriteOverride ?: (track?.isFavorite ?: false),
            inAnyPlaylist = inAnyPlaylist,
            shuffleEnabled = state.shuffleEnabled,
            repeatMode = when (state.repeatMode) {
                RepeatMode.OFF -> WearRepeatMode.OFF
                RepeatMode.ALL -> WearRepeatMode.ALL
                RepeatMode.ONE -> WearRepeatMode.ONE
            },
            artworkKey = track?.albumId?.takeIf { it.isNotBlank() } ?: track?.id,
            artworkUrl = track?.artworkUrl,
            audioQualityLabel = qualityLabel,
            streamQuality = when (state.streamQualitySelection) {
                StreamQualitySelection.AUTO -> WearStreamQuality.AUTO
                StreamQualitySelection.LOCAL,
                StreamQualitySelection.HIGH,
                -> WearStreamQuality.HIGH
                StreamQualitySelection.MP3_320 -> WearStreamQuality.MP3_320
                StreamQualitySelection.MP3_256 -> WearStreamQuality.MP3_256
                StreamQualitySelection.MP3_192 -> WearStreamQuality.MP3_192
                StreamQualitySelection.MP3_128 -> WearStreamQuality.MP3_128
            },
            queueContextLabel = state.queueContextLabel,
        )
    }

    fun toWearHomeSnapshot(
        allTracks: List<Track>,
        allAlbums: List<Album>,
        allArtists: List<Artist>,
        playlists: List<Playlist>,
        pinnedKeys: List<String>,
        isOffline: Boolean,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): WearHomeSnapshot {
        val feed = HomeDiscoveryEngine.buildHomeFeed(
            allTracks = allTracks,
            allAlbums = allAlbums,
            allArtists = allArtists,
            playlists = playlists,
            pinnedKeys = pinnedKeys,
            slot = DaylistSlot.current(),
            daylistRefreshNonce = 0L,
            isOffline = isOffline,
            jellyfinInstantMixTracks = emptyList(),
            jellyfinInstantMixFromServer = false,
        )

        val quickAccess = feed.quickAccessTiles.take(8).map { tile ->
            val (kind, id) = when (val target = tile.target) {
                is QuickAccessTarget.AlbumTarget -> WearBrowseKind.ALBUM to target.albumId
                is QuickAccessTarget.PlaylistTarget -> WearBrowseKind.PLAYLIST to target.playlistId
                is QuickAccessTarget.ArtistTarget -> WearBrowseKind.ARTIST to target.artistId
                is QuickAccessTarget.CollectionTarget -> when (target.section) {
                    LibraryCollectionSection.FAVORITES -> WearBrowseKind.FAVORITES to "favorites"
                    LibraryCollectionSection.DOWNLOADED -> WearBrowseKind.DOWNLOADED to "downloaded"
                }
            }
            WearBrowseItem(
                id = id,
                title = tile.title,
                subtitle = when (tile.kind) {
                    QuickAccessKind.ALBUM -> "Album"
                    QuickAccessKind.PLAYLIST -> "Playlist"
                    QuickAccessKind.ARTIST -> "Artist"
                    QuickAccessKind.FAVORITES -> "Favoriten"
                    QuickAccessKind.DOWNLOADED -> "Downloads"
                },
                kind = kind,
                isPinned = tile.isPinned,
                artworkUrl = tile.artworkUrl,
            )
        }

        val mixes = buildList {
            feed.daylist?.let { daylist ->
                val periodTitle = when (daylist.slot.period) {
                    com.musicplayer.feature.home.DaylistPeriod.LATE_NIGHT -> "Late Night Daylist"
                    com.musicplayer.feature.home.DaylistPeriod.MORNING -> "Morning Daylist"
                    com.musicplayer.feature.home.DaylistPeriod.AFTERNOON -> "Afternoon Daylist"
                    com.musicplayer.feature.home.DaylistPeriod.EVENING -> "Evening Daylist"
                }
                add(
                    WearBrowseItem(
                        id = SmartMixType.DAYLIST.routeKey,
                        title = periodTitle,
                        subtitle = "${daylist.tracks.size} Titel",
                        kind = WearBrowseKind.DAYLIST,
                        trackCount = daylist.tracks.size,
                        artworkUrl = daylist.artworkUrls.firstOrNull()
                            ?: daylist.tracks.firstOrNull { !it.artworkUrl.isNullOrBlank() }?.artworkUrl,
                    ),
                )
            }
            feed.smartMixes.take(6).forEach { mix ->
                add(
                    WearBrowseItem(
                        id = mix.type.routeKey,
                        title = mix.title,
                        subtitle = mix.subtitle,
                        kind = WearBrowseKind.SMART_MIX,
                        trackCount = mix.trackCount,
                        artworkUrl = mix.artworkUrls.firstOrNull(),
                    ),
                )
            }
        }

        val discoveryAlbums = (feed.unplayedGems + feed.recentlyAddedAlbums)
            .distinctBy { it.id }
            .take(12)
            .map { album ->
                WearBrowseItem(
                    id = album.id,
                    title = album.title,
                    subtitle = album.artistName,
                    kind = WearBrowseKind.ALBUM,
                    trackCount = album.trackCount,
                    isFavorite = album.isFavorite,
                    artworkUrl = album.artworkUrl,
                )
            }

        return WearHomeSnapshot(
            quickAccess = emptyList(),
            mixes = mixes,
            recentlyAddedAlbums = discoveryAlbums,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    /**
     * Builds the personal Library snapshot for Wear OS with **recently played playlists**
     * prioritized at the top, followed by built-in collections (Favoriten, Downloads),
     * playlists, curated albums, and artists.
     */
    fun toWearLibrarySnapshot(
        allTracks: List<Track>,
        allAlbums: List<Album>,
        allArtists: List<Artist>,
        playlists: List<Playlist>,
        playlistRecentTimestamps: Map<String, Long>,
        pinnedKeys: List<String>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): WearLibrarySnapshot {
        val favoriteCount = allTracks.count { it.isFavorite }
        val downloadedTracks = allTracks.filter { it.isDownloaded }
        val downloadedAlbumIds = downloadedTracks.mapNotNull { it.albumId }.toSet()
        val (folders, rootPlaylists) = PlaylistFolderCodec.groupPlaylists(playlists)

        val built = LibraryListBuilder.build(
            favoriteTrackCount = favoriteCount,
            downloadedTrackCount = downloadedTracks.size,
            downloadedAlbumIds = downloadedAlbumIds,
            playlistFolders = folders,
            rootPlaylists = rootPlaylists,
            allAlbums = allAlbums,
            allArtists = allArtists,
            activeFilter = null,
            sort = LibrarySort.ALPHABETICAL,
            pinnedKeys = pinnedKeys,
            favoritesTitle = "Favoriten",
            downloadedTitle = "Downloads",
        )

        val recentPlaylists = playlists
            .sortedWith(
                compareByDescending<Playlist> { playlistRecentTimestamps[it.id] ?: 0L }
                    .thenByDescending { LibraryListItem.playlistPinKey(it.id) in pinnedKeys }
                    .thenBy { it.name.lowercase() },
            )
            .take(MAX_RECENT_PLAYLISTS)
            .map { pl ->
                WearBrowseItem(
                    id = pl.id,
                    title = pl.name,
                    subtitle = "${pl.trackCount} Titel",
                    kind = WearBrowseKind.PLAYLIST,
                    trackCount = pl.trackCount,
                    isPinned = LibraryListItem.playlistPinKey(pl.id) in pinnedKeys,
                    hasDownloadedContent = pl.isAutoSyncDownloaded,
                    artworkUrl = pl.artworkUrl,
                    folderName = pl.folderName,
                )
            }

        val builtInCollections = built.filterIsInstance<LibraryListItem.BuiltInCollection>().map { item ->
            WearBrowseItem(
                id = item.section.routeKey,
                title = item.title,
                subtitle = "${item.trackCount} Titel",
                kind = when (item.section) {
                    LibraryCollectionSection.FAVORITES -> WearBrowseKind.FAVORITES
                    LibraryCollectionSection.DOWNLOADED -> WearBrowseKind.DOWNLOADED
                },
                trackCount = item.trackCount,
                isPinned = item.isPinned,
                hasDownloadedContent = item.hasDownloadedContent,
            )
        }

        val allWearPlaylists = playlists
            .sortedBy { it.name.lowercase() }
            .take(MAX_WEAR_ITEMS_PER_SECTION)
            .map { pl ->
                WearBrowseItem(
                    id = pl.id,
                    title = pl.name,
                    subtitle = pl.folderName?.let { "$it · ${pl.trackCount} Titel" }
                        ?: "${pl.trackCount} Titel",
                    kind = WearBrowseKind.PLAYLIST,
                    trackCount = pl.trackCount,
                    isPinned = LibraryListItem.playlistPinKey(pl.id) in pinnedKeys,
                    hasDownloadedContent = pl.isAutoSyncDownloaded,
                    artworkUrl = pl.artworkUrl,
                    folderName = pl.folderName,
                )
            }

        val curatedAlbums = built.filterIsInstance<LibraryListItem.AlbumItem>()
            .take(MAX_WEAR_ITEMS_PER_SECTION)
            .map { item ->
                WearBrowseItem(
                    id = item.album.id,
                    title = item.album.title,
                    subtitle = item.album.artistName,
                    kind = WearBrowseKind.ALBUM,
                    trackCount = item.album.trackCount,
                    isPinned = item.isPinned,
                    isFavorite = item.album.isFavorite,
                    hasDownloadedContent = item.hasDownloadedContent,
                    artworkUrl = item.album.artworkUrl,
                )
            }

        val curatedArtists = built.filterIsInstance<LibraryListItem.ArtistItem>()
            .take(MAX_WEAR_ITEMS_PER_SECTION)
            .map { item ->
                WearBrowseItem(
                    id = item.artist.id,
                    title = item.artist.name,
                    subtitle = "${item.artist.albumCount} Alben",
                    kind = WearBrowseKind.ARTIST,
                    trackCount = item.artist.albumCount,
                    isPinned = item.isPinned,
                    isFavorite = item.artist.isFavorite,
                    artworkUrl = item.artist.artworkUrl,
                )
            }

        return WearLibrarySnapshot(
            recentPlaylists = recentPlaylists,
            builtInCollections = builtInCollections,
            playlists = allWearPlaylists,
            albums = curatedAlbums,
            artists = curatedArtists,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    fun toWearCatalogSnapshot(
        allAlbums: List<Album>,
        allArtists: List<Artist>,
        playlists: List<Playlist>,
        allTracks: List<Track>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): WearCatalogSnapshot {
        val albums = allAlbums
            .sortedBy { it.title.lowercase() }
            .take(MAX_WEAR_ITEMS_PER_SECTION)
            .map { album ->
                WearBrowseItem(
                    id = album.id,
                    title = album.title,
                    subtitle = album.artistName,
                    kind = WearBrowseKind.ALBUM,
                    trackCount = album.trackCount,
                    isFavorite = album.isFavorite,
                    artworkUrl = album.artworkUrl,
                )
            }

        val artists = allArtists
            .sortedBy { it.name.lowercase() }
            .take(MAX_WEAR_ITEMS_PER_SECTION)
            .map { artist ->
                WearBrowseItem(
                    id = artist.id,
                    title = artist.name,
                    subtitle = "${artist.albumCount} Alben",
                    kind = WearBrowseKind.ARTIST,
                    trackCount = artist.albumCount,
                    isFavorite = artist.isFavorite,
                    artworkUrl = artist.artworkUrl,
                )
            }

        val wearPlaylists = playlists
            .sortedBy { it.name.lowercase() }
            .take(MAX_WEAR_ITEMS_PER_SECTION)
            .map { pl ->
                WearBrowseItem(
                    id = pl.id,
                    title = pl.name,
                    subtitle = "${pl.trackCount} Titel",
                    kind = WearBrowseKind.PLAYLIST,
                    trackCount = pl.trackCount,
                    hasDownloadedContent = pl.isAutoSyncDownloaded,
                    artworkUrl = pl.artworkUrl,
                    folderName = pl.folderName,
                )
            }

        val tracks = allTracks
            .sortedByDescending { it.lastPlayedAt ?: 0L }
            .take(MAX_WEAR_ITEMS_PER_SECTION)
            .map { track ->
                WearBrowseItem(
                    id = track.id,
                    title = track.title,
                    subtitle = track.artistName,
                    kind = WearBrowseKind.TRACK,
                    isFavorite = track.isFavorite,
                    hasDownloadedContent = track.isDownloaded,
                    artworkUrl = track.artworkUrl,
                )
            }

        return WearCatalogSnapshot(
            albums = albums,
            artists = artists,
            playlists = wearPlaylists,
            tracks = tracks,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    fun toWearTrackItem(track: Track): WearTrackItem = WearTrackItem(
        id = track.id,
        title = track.title,
        artistName = track.artistName,
        albumName = track.albumName,
        durationMs = track.durationMs,
        isFavorite = track.isFavorite,
        isDownloaded = track.isDownloaded,
        artworkUrl = track.artworkUrl,
    )

    fun toWearPlaylistPickerSnapshot(
        requestId: String,
        track: Track,
        playlists: List<Playlist>,
        selectedPlaylistIds: Set<String>,
    ): WearPlaylistPickerSnapshot {
        val sorted = playlists.sortedWith(
            compareByDescending<Playlist> { it.id in selectedPlaylistIds }
                .thenBy { it.folderName?.lowercase().orEmpty() }
                .thenBy { it.name.lowercase() },
        )
        return WearPlaylistPickerSnapshot(
            requestId = requestId,
            trackId = track.id,
            trackTitle = track.title,
            artistName = track.artistName,
            isFavorite = track.isFavorite,
            playlists = sorted.map { pl ->
                WearPlaylistOption(
                    id = pl.id,
                    name = pl.name,
                    folderName = pl.folderName,
                    trackCount = pl.trackCount,
                    isSelected = pl.id in selectedPlaylistIds,
                )
            },
        )
    }

    private fun buildQualityLabel(track: Track?, state: PlaybackState): String? {
        if (track == null) return null
        val codec = track.codec?.uppercase() ?: track.container?.uppercase()
        val bitDepth = track.bitDepth
        val sampleKhz = track.sampleRate?.let { hz ->
            if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format("%.1f kHz", hz / 1000f)
        }
        return when {
            state.transcodedBitrateKbps != null -> "MP3 · ${state.transcodedBitrateKbps} kbps"
            codec != null && bitDepth != null && sampleKhz != null -> "$codec · ${bitDepth}-bit/$sampleKhz"
            codec != null -> codec
            else -> null
        }
    }
}
