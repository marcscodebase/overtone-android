package io.saier.overtone.wear.ui.components

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearVolumeState
import io.saier.overtone.wear.ui.theme.LocalOvertoneAccents
import io.saier.overtone.wear.ui.theme.OvertoneOledBlack
import kotlinx.coroutines.delay

/**
 * View 2 (Swipe down from Retro Vinyl): Standard Player Controls optimized for Pixel Watch 4 45mm.
 *
 * - Center Play/Pause pill, Left Previous, Right Skip
 * - Outer progress ring with top clock notch
 * - 2-stage Save button below (`+` adds directly to Favorites; `✓` opens Playlist Picker)
 * - Volume button & rotary crown control
 */
@Composable
fun PlayerControlsScreen(
    playback: WearPlaybackState,
    volume: WearVolumeState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSaveClick: () -> Unit,
    onVolumeBump: () -> Unit,
    onToggleShuffle: () -> Unit,
    onQualityClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val dynamicAccents = LocalOvertoneAccents.current

    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(playback.isPlaying, playback.trackId, playback.positionUpdatedAtEpochMs) {
        nowEpochMs = System.currentTimeMillis()
        while (playback.isPlaying && playback.hasActiveTrack) {
            delay(500L)
            nowEpochMs = System.currentTimeMillis()
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = playback.progressFraction(nowEpochMs),
        animationSpec = tween(durationMillis = 380, easing = LinearOutSlowInEasing),
        label = "playerProgress",
    )

    // Material 3 Expressive subtle shape morph: circular when paused, squircle when playing
    val playCornerRadius by animateDpAsState(
        targetValue = if (playback.isPlaying) 18.dp else 30.dp,
        animationSpec = tween(durationMillis = 220),
        label = "playCorner",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OvertoneOledBlack)
            .testTag("player_controls_screen"),
        contentAlignment = Alignment.Center,
    ) {
        CircularClockNotchProgressRing(
            progress = animatedProgress,
            trackColor = dynamicAccents.progressTrackColor,
            progressColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 28.dp, bottom = 18.dp, start = 18.dp, end = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top section: Track Title, Artist, and optional Lossless quality pill
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = playback.title.ifBlank { "Overtone" },
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    ),
                    color = dynamicAccents.titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(iterations = Int.MAX_VALUE)
                        .testTag("player_track_title"),
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = playback.artistName.ifBlank { "Bereit zur Wiedergabe" },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = dynamicAccents.artistColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                playback.audioQualityLabel?.takeIf { it.isNotBlank() }?.let { badge ->
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(enabled = playback.hasActiveTrack) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onQualityClick()
                            }
                            .padding(start = 9.dp, end = 6.dp, top = 3.dp, bottom = 3.dp)
                            .testTag("player_quality_badge"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Audioqualität ändern",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }

            // Center section: Left = Previous, Center = Play/Pause, Right = Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkipPrevious()
                    },
                    enabled = playback.hasActiveTrack,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("player_prev_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Zurück",
                        modifier = Modifier.size(24.dp),
                    )
                }

                FilledIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTogglePlayPause()
                    },
                    shapes = IconButtonDefaults.shapes(
                        shape = RoundedCornerShape(playCornerRadius),
                    ),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .size(58.dp)
                        .testTag("player_play_pause_button"),
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Abspielen",
                        modifier = Modifier.size(32.dp),
                    )
                }

                FilledTonalIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSkipNext()
                    },
                    enabled = playback.hasActiveTrack,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("player_next_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Weiter",
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            // Bottom utility row: Shuffle · 2-stage Save (+ / ✓) · Volume
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleShuffle()
                    },
                    enabled = playback.hasActiveTrack,
                    colors = if (playback.shuffleEnabled) {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        IconButtonDefaults.filledTonalIconButtonColors()
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("player_shuffle_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        modifier = Modifier.size(17.dp),
                    )
                }

                // 2-Stage Save Button: 1st tap adds to Favorites; 2nd tap opens Playlist Picker
                FilledIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSaveClick()
                    },
                    enabled = playback.hasActiveTrack,
                    colors = if (playback.isSaved) {
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("player_save_button"),
                ) {
                    Icon(
                        imageVector = if (playback.isSaved) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.AddCircleOutline
                        },
                        contentDescription = if (playback.isSaved) {
                            "Playlists auswählen"
                        } else {
                            "Zu Favoriten hinzufügen"
                        },
                        modifier = Modifier.size(21.dp),
                    )
                }

                FilledTonalIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onVolumeBump()
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("player_volume_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Lautstärke (${volume.current}/${volume.max})",
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}
