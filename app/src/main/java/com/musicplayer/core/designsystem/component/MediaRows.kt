package com.musicplayer.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musicplayer.R
import com.musicplayer.core.common.Formatters
import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.Track

val LocalSavedTrackIds = compositionLocalOf<Set<String>> { emptySet() }
val LocalOnSaveTrack = staticCompositionLocalOf<((Track) -> Unit)?> { null }
val LocalOnPlayNextTrack = staticCompositionLocalOf<((Track) -> Unit)?> { null }
val LocalOnStartInstantMix = staticCompositionLocalOf<((Track) -> Unit)?> { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackRow(
    track: Track,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    enableSwipeToQueue: Boolean = true,
    showArtwork: Boolean = true,
    trackNumberOverride: Int? = null,
    leadingRank: Int? = null,
    subtitleOverride: String? = null,
    isTrackSaved: Boolean = track.isFavorite || track.id in LocalSavedTrackIds.current,
    onSaveOrAddToPlaylist: (() -> Unit)? = LocalOnSaveTrack.current?.let { handler -> { handler(track) } },
    onPlayNext: (() -> Unit)? = LocalOnPlayNextTrack.current?.let { handler -> { handler(track) } },
    onStartInstantMix: (() -> Unit)? = LocalOnStartInstantMix.current?.let { handler -> { handler(track) } },
    onAddToQueue: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onToggleDownload: (() -> Unit)? = null,
    onGoToAlbum: (() -> Unit)? = null,
    onGoToArtist: (() -> Unit)? = null,
    extraMenuActionLabel: String? = null,
    onExtraMenuAction: (() -> Unit)? = null,
) {
    // Favorites and playlists are Jellyfin server-backed lists; local-only songs have no
    // server item to sync with, so their save/add actions are intentionally hidden.
    val effectiveSaveOrAddToPlaylist = if (track.isLocalOnly) null else onSaveOrAddToPlaylist
    val effectiveAddToPlaylist = if (track.isLocalOnly) null else onAddToPlaylist
    val effectivePlayNext = if (enabled) onPlayNext else null
    val effectiveStartInstantMix = if (enabled && !track.isLocalOnly) onStartInstantMix else null
    if (enabled && enableSwipeToQueue && onAddToQueue != null) {
        val haptic = LocalHapticFeedback.current
        val dismissState = rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                if (value == SwipeToDismissBoxValue.StartToEnd) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onAddToQueue()
                }
                // Always snap the row back to its resting position like Spotify
                false
            },
        )

        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = true,
            enableDismissFromEndToStart = false,
            modifier = modifier.fillMaxWidth(),
            backgroundContent = {
                val isSwiping = dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd
                val swipeIconScale by animateFloatAsState(
                    targetValue = if (isSwiping) 1.2f else 0.9f,
                    animationSpec = ExpressiveMotion.playfulOvershoot(),
                    label = "swipe_queue_icon_scale",
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = stringResource(R.string.queue_add_to_queue),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.graphicsLayer {
                            scaleX = swipeIconScale
                            scaleY = swipeIconScale
                        },
                    )
                    Text(
                        text = stringResource(R.string.queue_add_to_queue),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            },
        ) {
            TrackRowContent(
                track = track,
                isPlaying = isPlaying,
                onClick = onClick,
                enabled = enabled,
                showArtwork = showArtwork,
                trackNumberOverride = trackNumberOverride,
                leadingRank = leadingRank,
                subtitleOverride = subtitleOverride,
                isTrackSaved = isTrackSaved,
                onSaveOrAddToPlaylist = effectiveSaveOrAddToPlaylist,
                onPlayNext = effectivePlayNext,
                onStartInstantMix = effectiveStartInstantMix,
                onAddToQueue = onAddToQueue,
                onAddToPlaylist = effectiveAddToPlaylist,
                onToggleDownload = onToggleDownload,
                onGoToAlbum = onGoToAlbum,
                onGoToArtist = onGoToArtist,
                extraMenuActionLabel = extraMenuActionLabel,
                onExtraMenuAction = onExtraMenuAction,
            )
        }
    } else {
        TrackRowContent(
            track = track,
            isPlaying = isPlaying,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            showArtwork = showArtwork,
            trackNumberOverride = trackNumberOverride,
            leadingRank = leadingRank,
            subtitleOverride = subtitleOverride,
            isTrackSaved = isTrackSaved,
            onSaveOrAddToPlaylist = effectiveSaveOrAddToPlaylist,
            onPlayNext = effectivePlayNext,
            onStartInstantMix = effectiveStartInstantMix,
            onAddToQueue = if (enabled) onAddToQueue else null,
            onAddToPlaylist = effectiveAddToPlaylist,
            onToggleDownload = onToggleDownload,
            onGoToAlbum = onGoToAlbum,
            onGoToArtist = onGoToArtist,
            extraMenuActionLabel = extraMenuActionLabel,
            onExtraMenuAction = onExtraMenuAction,
        )
    }
}

@Composable
private fun TrackRowContent(
    track: Track,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showArtwork: Boolean = true,
    trackNumberOverride: Int? = null,
    leadingRank: Int? = null,
    subtitleOverride: String? = null,
    isTrackSaved: Boolean = false,
    onSaveOrAddToPlaylist: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onStartInstantMix: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onToggleDownload: (() -> Unit)? = null,
    onGoToAlbum: (() -> Unit)? = null,
    onGoToArtist: (() -> Unit)? = null,
    extraMenuActionLabel: String? = null,
    onExtraMenuAction: (() -> Unit)? = null,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val fastScrollPadding = LocalFastScrollerSafePadding.current
    val hasAlbumLink = onGoToAlbum != null && !track.albumId.isNullOrBlank()
    val hasArtistLink = onGoToArtist != null && track.resolvedArtists.isNotEmpty()
    val showDownloadAction = onToggleDownload != null && !track.isLocalOnly
    val hasMenu = onPlayNext != null ||
        onStartInstantMix != null ||
        onAddToQueue != null ||
        onAddToPlaylist != null || showDownloadAction ||
        hasAlbumLink || hasArtistLink ||
        (extraMenuActionLabel != null && onExtraMenuAction != null)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.42f)
            .padding(
                start = 16.dp + fastScrollPadding.start,
                end = (if (hasMenu || onSaveOrAddToPlaylist != null) 4.dp else 16.dp) + fastScrollPadding.end,
                top = 8.dp,
                bottom = 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArtwork) {
            if (leadingRank != null) {
                Text(
                    text = leadingRank.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isPlaying) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(26.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            ArtworkCard(
                imageUrl = track.artworkUrl,
                contentDescription = track.albumName,
                shape = MaterialTheme.shapes.extraSmall,
                fallbackIconSize = 22.dp,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
        } else {
            val numberText = (trackNumberOverride ?: track.trackNumber)?.toString() ?: "•"
            Text(
                text = numberText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isPlaying) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
                modifier = Modifier.width(32.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }

        val titleColor by animateColorAsState(
            targetValue = if (isPlaying) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            animationSpec = tween(durationMillis = 220),
            label = "track_row_title_color",
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AnimatedVisibility(
                    visible = isPlaying,
                    enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.6f, animationSpec = ExpressiveMotion.snappySpring()) + expandHorizontally(),
                    exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.6f) + shrinkHorizontally(),
                ) {
                    // Read LocalIsPlaybackPlaying strictly inside the active row so inactive
                    // LazyColumn rows never recompose on play/pause toggles.
                    AnimatedEqualizerBars(
                        isAnimating = LocalIsPlaybackPlaying.current,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (track.isDownloaded) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = subtitleOverride ?: track.artistName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = Formatters.formatDuration(track.durationMs),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (onSaveOrAddToPlaylist != null) {
            AnimatedSaveIconButton(
                isSaved = isTrackSaved,
                onClick = onSaveOrAddToPlaylist,
                iconSize = 20.dp,
                modifier = Modifier.size(38.dp),
            )
        }

        if (hasMenu) {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.track_more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (onPlayNext != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.queue_play_next)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.SkipNext, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onPlayNext()
                            },
                        )
                    }
                    if (onAddToQueue != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.queue_add_to_queue)) },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onAddToQueue()
                            },
                        )
                    }
                    if (onStartInstantMix != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.track_start_instant_mix)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onStartInstantMix()
                            },
                        )
                    }
                    if (onAddToPlaylist != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.playlist_add_to)) },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            },
                        )
                    }
                    if (showDownloadAction) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (track.isDownloaded) {
                                            R.string.download_remove
                                        } else {
                                            R.string.action_download
                                        },
                                    ),
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (track.isDownloaded) {
                                        Icons.Rounded.Delete
                                    } else {
                                        Icons.Rounded.Download
                                    },
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleDownload()
                            },
                        )
                    }
                    if (hasAlbumLink) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.track_go_to_album)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Album, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onGoToAlbum()
                            },
                        )
                    }
                    if (hasArtistLink) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.track_go_to_artist)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Person, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onGoToArtist()
                            },
                        )
                    }
                    if (extraMenuActionLabel != null && onExtraMenuAction != null) {
                        DropdownMenuItem(
                            text = { Text(extraMenuActionLabel) },
                            onClick = {
                                menuExpanded = false
                                onExtraMenuAction()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumCarouselCard(
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitleOverride: String? = null,
) {
    Column(
        modifier = modifier
            .width(148.dp)
            .bouncyClickable(pressedScale = 0.96f, shape = MaterialTheme.shapes.small, onClick = onClick),
    ) {
        ArtworkCard(
            imageUrl = album.artworkUrl,
            contentDescription = album.title,
            fallbackIcon = Icons.Rounded.Album,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitleOverride ?: album.artistName,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PlaylistCarouselCard(
    playlist: Playlist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(148.dp)
            .bouncyClickable(pressedScale = 0.96f, shape = MaterialTheme.shapes.small, onClick = onClick),
    ) {
        ArtworkCard(
            imageUrl = playlist.artworkUrl,
            contentDescription = playlist.name,
            fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = listOfNotNull(
            playlist.folderName,
            "${playlist.trackCount} songs",
        ).joinToString(" • ")
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ArtistCircleCard(
    artist: Artist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(120.dp)
            .bouncyClickable(pressedScale = 0.95f, shape = MaterialTheme.shapes.small, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ArtworkCard(
            imageUrl = artist.artworkUrl,
            contentDescription = artist.name,
            shape = CircleShape,
            fallbackIcon = Icons.Rounded.Person,
            modifier = Modifier.size(112.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun CollectionDetailHeader(
    title: String,
    subtitle: String,
    metadata: String?,
    artworkUrl: String?,
    isCircularArtwork: Boolean,
    canPlay: Boolean,
    onPlayClick: () -> Unit,
    onShuffleClick: () -> Unit,
    modifier: Modifier = Modifier,
    onSubtitleClick: (() -> Unit)? = null,
    onArtworkClick: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            ArtworkCard(
                imageUrl = artworkUrl,
                contentDescription = title,
                shape = if (isCircularArtwork) CircleShape else MaterialTheme.shapes.medium,
                fallbackIcon = if (isCircularArtwork) Icons.Rounded.Person else Icons.Rounded.Album,
                fallbackIconSize = 64.dp,
                modifier = Modifier.size(220.dp),
                onClick = onArtworkClick,
            )
            if (onArtworkClick != null) {
                Box(
                    modifier = Modifier
                        .padding(10.dp)
                        .size(30.dp)
                        .background(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ZoomIn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.titleMedium,
            color = if (onSubtitleClick != null) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(CircleShape)
                .let { mod ->
                    if (onSubtitleClick != null) {
                        mod
                            .clickable(onClick = onSubtitleClick)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    } else {
                        mod
                    }
                },
        )
        if (!metadata.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = metadata,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val playInteraction = remember { MutableInteractionSource() }
            val shuffleInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = onPlayClick,
                enabled = canPlay,
                interactionSource = playInteraction,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .pressScale(playInteraction, pressedScale = 0.95f, enabled = canPlay),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_play))
            }
            FilledTonalButton(
                onClick = onShuffleClick,
                enabled = canPlay,
                interactionSource = shuffleInteraction,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .pressScale(shuffleInteraction, pressedScale = 0.95f, enabled = canPlay),
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_shuffle))
            }
        }
    }
}
