package com.musicplayer.feature.library.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicplayer.R
import com.musicplayer.core.common.Formatters
import com.musicplayer.core.designsystem.component.AnimatedFavoriteIconButton
import com.musicplayer.core.designsystem.component.CollectionDetailHeader
import com.musicplayer.core.designsystem.component.EmptyState
import com.musicplayer.core.designsystem.component.OfflineStatusBanner
import com.musicplayer.core.designsystem.component.SwipeDownToDismissContainer
import com.musicplayer.core.designsystem.component.TrackRow
import com.musicplayer.core.designsystem.component.isAtTopOfList
import com.musicplayer.core.model.Track

@Composable
fun AlbumDetailRoute(
    onBackClick: () -> Unit,
    onArtistClick: (String) -> Unit,
    onGoToTrackArtist: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleTrackDownload: (Track) -> Unit,
    onDownloadAlbum: (albumId: String, title: String) -> Unit,
    onRemoveAlbumDownload: (albumId: String, title: String) -> Unit,
    viewModel: AlbumDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AlbumDetailScreen(
        state = state,
        onBackClick = onBackClick,
        onArtistClick = onArtistClick,
        onPlayAll = viewModel::onPlayAll,
        onShuffleAll = viewModel::onShuffleAll,
        onTrackClick = viewModel::onTrackClick,
        onAddToQueue = viewModel::onAddToQueue,
        onToggleAlbumFavorite = viewModel::onToggleAlbumFavorite,
        onGoToTrackArtist = onGoToTrackArtist,
        onAddToPlaylist = onAddToPlaylist,
        onToggleTrackDownload = onToggleTrackDownload,
        onDownloadAlbum = onDownloadAlbum,
        onRemoveAlbumDownload = onRemoveAlbumDownload,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumDetailScreen(
    state: AlbumDetailUiState,
    onBackClick: () -> Unit,
    onArtistClick: (String) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onTrackClick: (Int) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onToggleAlbumFavorite: () -> Unit,
    onGoToTrackArtist: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleTrackDownload: (Track) -> Unit,
    onDownloadAlbum: (albumId: String, title: String) -> Unit,
    onRemoveAlbumDownload: (albumId: String, title: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val trackListItems = remember(state.tracks) { AlbumTrackListBuilder.build(state.tracks) }
    SwipeDownToDismissContainer(
        isAtTop = { listState.isAtTopOfList() },
        onDismiss = onBackClick,
        modifier = modifier,
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    state.album?.let { album ->
                        if (!album.isLocalOnly) {
                            val allTracksDownloaded =
                                state.tracks.isNotEmpty() && state.tracks.all { it.isDownloaded }
                            IconButton(
                                enabled = !state.isDownloadingAny,
                                onClick = {
                                    if (state.isAlbumPinnedDownloaded || allTracksDownloaded) {
                                        onRemoveAlbumDownload(album.id, album.title)
                                    } else {
                                        onDownloadAlbum(album.id, album.title)
                                    }
                                },
                            ) {
                                when {
                                    state.isDownloadingAny -> {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    }

                                    state.isAlbumPinnedDownloaded || allTracksDownloaded -> {
                                        Icon(
                                            imageVector = Icons.Rounded.DownloadDone,
                                            contentDescription = stringResource(R.string.download_remove_album),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }

                                    else -> {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = stringResource(R.string.download_album),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            AnimatedFavoriteIconButton(
                                isFavorite = album.isFavorite,
                                onClick = onToggleAlbumFavorite,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        val album = state.album
        if (album == null && state.tracks.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.detail_not_found_title),
                subtitle = stringResource(R.string.detail_not_found_subtitle),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            val totalDurationMs = state.tracks.sumOf { it.durationMs }
            val metadata = listOfNotNull(
                album?.year?.toString(),
                "${state.tracks.size} songs",
                totalDurationMs.takeIf { it > 0L }?.let(Formatters::formatDuration),
            ).joinToString(" • ")

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item(key = "album_offline_banner") {
                    OfflineStatusBanner(status = state.offlineStatus)
                }
                item(key = "album_header") {
                    val artistId = album?.artistId ?: state.tracks.firstOrNull()?.artistId
                    CollectionDetailHeader(
                        title = album?.title ?: state.tracks.firstOrNull()?.albumName.orEmpty(),
                        subtitle = album?.artistName ?: state.tracks.firstOrNull()?.artistName.orEmpty(),
                        metadata = metadata,
                        artworkUrl = album?.artworkUrl ?: state.tracks.firstOrNull()?.artworkUrl,
                        isCircularArtwork = false,
                        canPlay = state.playableTracks.isNotEmpty(),
                        onPlayClick = onPlayAll,
                        onShuffleClick = onShuffleAll,
                        onSubtitleClick = artistId?.let { id -> { onArtistClick(id) } },
                    )
                }
                items(
                    items = trackListItems,
                    key = { it.key },
                    contentType = { item ->
                        if (item is AlbumTrackListItem.DiscHeader) "disc_header" else "track"
                    },
                ) { item ->
                    when (item) {
                        is AlbumTrackListItem.DiscHeader -> DiscHeaderRow(discNumber = item.discNumber)
                        is AlbumTrackListItem.TrackItem -> TrackRow(
                            track = item.track,
                            isPlaying = item.track.id == state.activeTrackId,
                            enabled = !state.isOffline || item.track.isDownloaded,
                            showArtwork = false,
                            trackNumberOverride = item.displayNumber,
                            onClick = { onTrackClick(item.trackIndex) },
                            onAddToQueue = { onAddToQueue(item.track) },
                            onAddToPlaylist = { onAddToPlaylist(item.track) },
                            onToggleDownload = { onToggleTrackDownload(item.track) },
                            onGoToArtist = { onGoToTrackArtist(item.track) },
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun DiscHeaderRow(
    discNumber: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = stringResource(R.string.album_disc_header, discNumber),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}
