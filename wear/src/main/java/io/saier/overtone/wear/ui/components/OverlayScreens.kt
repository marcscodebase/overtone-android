package io.saier.overtone.wear.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.Text
import io.saier.overtone.wear.R
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearTrackItem
import io.saier.overtone.wear.protocol.WearVolumeState
import io.saier.overtone.wear.ui.CollectionDetailOverlayState
import io.saier.overtone.wear.ui.PlaylistPickerOverlayState
import io.saier.overtone.wear.ui.theme.OvertoneOledBlack
import kotlinx.coroutines.yield

/**
 * Full-screen Wear OS Playlist & Favorites selector opened when tapping the Save button again
 * on an already-saved song.
 */
@Composable
fun PlaylistPickerScreen(
    state: PlaylistPickerOverlayState,
    onToggleFavorite: () -> Unit,
    onTogglePlaylist: (String) -> Unit,
    onCommit: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(state.snapshot != null) {
        if (state.snapshot != null) {
            yield()
            runCatching { focusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OvertoneOledBlack)
            .testTag("playlist_picker_screen"),
    ) {
        if (state.isLoading || state.snapshot == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            val snapshot = state.snapshot
            ScalingLazyColumn(
                state = listState,
                autoCentering = null,
                rotaryScrollableBehavior = null,
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester,
                    )
                    .testTag("playlist_picker_list"),
                contentPadding = PaddingValues(top = 34.dp, bottom = 74.dp, start = 14.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "picker_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.picker_title),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = snapshot.trackTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                // Favorites toggle row
                item(key = "picker_favorite") {
                    CheckboxButton(
                        checked = state.selectedFavorite,
                        onCheckedChange = { onToggleFavorite() },
                        icon = {
                            Icon(
                                imageVector = if (state.selectedFavorite) {
                                    Icons.Rounded.Favorite
                                } else {
                                    Icons.Rounded.FavoriteBorder
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.picker_favorites),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("picker_favorite_toggle"),
                    )
                }

                if (snapshot.playlists.isNotEmpty()) {
                    item(key = "picker_playlists_header") {
                        ListHeader {
                            Text(
                                text = stringResource(R.string.section_playlists),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    items(snapshot.playlists, key = { "pl_${it.id}" }) { playlist ->
                        val isChecked = playlist.id in state.selectedPlaylistIds
                        CheckboxButton(
                            checked = isChecked,
                            onCheckedChange = { onTogglePlaylist(playlist.id) },
                            icon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = playlist.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            secondaryLabel = playlist.folderName?.let { folder ->
                                {
                                    Text(
                                        text = folder,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("picker_playlist_${playlist.id}"),
                        )
                    }
                }

                item(key = "picker_cancel") {
                    FilledTonalButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Abbrechen", fontSize = 12.sp)
                    }
                }
            }

            // Bottom gradient scrim + curved Material 3 Expressive EdgeButton for 1-tap Save
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.45f to Color(0xCC000000),
                            1.0f to OvertoneOledBlack,
                        ),
                    ),
                contentAlignment = Alignment.BottomCenter,
            ) {
                EdgeButton(
                    onClick = onCommit,
                    enabled = !state.isSaving,
                    buttonSize = EdgeButtonSize.Small,
                    modifier = Modifier.testTag("picker_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.action_save),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = stringResource(R.string.action_save), fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * Drill-down track list for a Playlist, Album, Artist, Favorites, Downloads, or Home Mix.
 */
@Composable
fun CollectionDetailScreen(
    state: CollectionDetailOverlayState,
    onPlayAll: (shuffle: Boolean) -> Unit,
    onPlayTrack: (WearTrackItem) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(!state.isLoading) {
        if (!state.isLoading) {
            yield()
            runCatching { focusRequester.requestFocus() }
        }
    }
    val tracks = state.response?.tracks.orEmpty()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OvertoneOledBlack)
            .testTag("collection_detail_screen"),
    ) {
        if (state.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            ScalingLazyColumn(
                state = listState,
                autoCentering = null,
                rotaryScrollableBehavior = null,
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester,
                    ),
                contentPadding = PaddingValues(top = 34.dp, bottom = 52.dp, start = 14.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "detail_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        if (state.subtitle.isNotBlank()) {
                            Text(
                                text = state.subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Play & Shuffle action row
                item(key = "detail_actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("detail_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Zurück",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        FilledIconButton(
                            onClick = { onPlayAll(false) },
                            enabled = tracks.isNotEmpty(),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("detail_play_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.action_play),
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onPlayAll(true) },
                            enabled = tracks.isNotEmpty(),
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("detail_shuffle_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = stringResource(R.string.action_shuffle),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                if (tracks.isEmpty()) {
                    item(key = "detail_empty") {
                        Text(
                            text = "Keine Titel vorhanden",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        )
                    }
                } else {
                    items(tracks, key = { "tr_${it.id}" }) { track ->
                        WearTrackRow(
                            track = track,
                            onClick = { onPlayTrack(track) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WearTrackRow(
    track: WearTrackItem,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("detail_track_${track.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = if (track.isFavorite) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (track.artistName.isNotBlank()) {
                    Text(
                        text = track.artistName,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Audio streaming quality selector opened when tapping the quality badge pill on Player Controls.
 */
@Composable
fun QualityPickerScreen(
    currentQuality: WearStreamQuality,
    activeBadgeLabel: String?,
    onSelectQuality: (WearStreamQuality) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        yield()
        runCatching { focusRequester.requestFocus() }
    }
    val options = listOf(
        QualityPickerRow(
            quality = WearStreamQuality.AUTO,
            title = "Auto",
            subtitle = activeBadgeLabel?.takeIf { currentQuality == WearStreamQuality.AUTO }
                ?.let { "Aktiv: $it" }
                ?: "Standard & Ausgabegerät",
        ),
        QualityPickerRow(
            quality = WearStreamQuality.HIGH,
            title = "Lossless",
            subtitle = "Original · Direkt",
        ),
        QualityPickerRow(
            quality = WearStreamQuality.MP3_320,
            title = "320 kbps",
            subtitle = "MP3 · Hoch",
        ),
        QualityPickerRow(
            quality = WearStreamQuality.MP3_256,
            title = "256 kbps",
            subtitle = "MP3 · Mittel-Hoch",
        ),
        QualityPickerRow(
            quality = WearStreamQuality.MP3_192,
            title = "192 kbps",
            subtitle = "MP3 · Ausgewogen",
        ),
        QualityPickerRow(
            quality = WearStreamQuality.MP3_128,
            title = "128 kbps",
            subtitle = "MP3 · Datensparend",
        ),
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OvertoneOledBlack)
            .testTag("quality_picker_screen"),
    ) {
        ScalingLazyColumn(
            state = listState,
            autoCentering = null,
            rotaryScrollableBehavior = null,
            modifier = Modifier
                .fillMaxSize()
                .rotaryScrollable(
                    behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                    focusRequester = focusRequester,
                )
                .testTag("quality_picker_list"),
            contentPadding = PaddingValues(top = 34.dp, bottom = 48.dp, start = 14.dp, end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(key = "quality_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Audioqualität",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            items(options, key = { it.quality.name }) { opt ->
                val isSelected = opt.quality == currentQuality
                RadioButton(
                    selected = isSelected,
                    onSelect = { onSelectQuality(opt.quality) },
                    icon = {
                        Icon(
                            imageVector = when (opt.quality) {
                                WearStreamQuality.AUTO -> Icons.Rounded.AutoAwesome
                                WearStreamQuality.HIGH -> Icons.Rounded.HighQuality
                                else -> Icons.Rounded.GraphicEq
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    label = {
                        Text(
                            text = opt.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = opt.subtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quality_option_${opt.quality.name.lowercase()}"),
                )
            }

            item(key = "quality_back") {
                FilledTonalButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 12.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Zurück", fontSize = 12.sp)
                }
            }
        }
    }
}

private data class QualityPickerRow(
    val quality: WearStreamQuality,
    val title: String,
    val subtitle: String,
)

/**
 * Radial volume arc on the right edge of the round Pixel Watch 4 display while turning the crown.
 */
@Composable
fun VolumeArcOverlay(
    visible: Boolean,
    volume: WearVolumeState,
    modifier: Modifier = Modifier,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
    val fillColor = MaterialTheme.colorScheme.primary
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 5.dp.toPx()
            val inset = 8.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            // Right-edge arc from +35° up to -35° (70° sweep)
            drawArc(
                color = trackColor,
                startAngle = -35f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            val fillSweep = 70f * volume.fraction
            if (fillSweep > 0.5f) {
                drawArc(
                    color = fillColor,
                    startAngle = 35f - fillSweep,
                    sweepAngle = fillSweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
    }
}

@Composable
fun FeedbackToastPill(
    message: String?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = 16.dp, start = 24.dp, end = 24.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("feedback_toast_pill"),
        ) {
            Text(
                text = message.orEmpty(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
