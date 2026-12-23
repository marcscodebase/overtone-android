package com.musicplayer.feature.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musicplayer.core.designsystem.component.AnimatedPlayPauseIcon
import com.musicplayer.core.designsystem.component.AnimatedSaveIconButton
import com.musicplayer.core.designsystem.component.ArtworkCard
import com.musicplayer.core.designsystem.component.ExpressiveMotion
import com.musicplayer.core.designsystem.component.LocalLeftHandedMode
import com.musicplayer.core.designsystem.component.pressScale
import com.musicplayer.core.model.Track
import com.musicplayer.player.PlaybackState
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun MiniPlayer(
    state: PlaybackState,
    isTrackSaved: Boolean,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSaveOrAddToPlaylist: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack ?: return
    val isLeftHanded = LocalLeftHandedMode.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val maxVisualDragPx = with(density) { 84.dp.toPx() }
    val dragOffsetX = remember { Animatable(0f) }
    var lastSkipDirection by remember { mutableIntStateOf(1) }

    val latestOnSkipNext by rememberUpdatedState(onSkipNext)
    val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)

    // Snap progress immediately on track change so the bar never visibly animates backward 85% -> 0%
    val progressAnim = remember { Animatable(state.progressFraction.coerceIn(0f, 1f)) }
    LaunchedEffect(track.id) {
        dragOffsetX.snapTo(0f)
        progressAnim.snapTo(state.progressFraction.coerceIn(0f, 1f))
    }
    LaunchedEffect(track.id, state.progressFraction) {
        val target = state.progressFraction.coerceIn(0f, 1f)
        if (abs(target - progressAnim.value) > 0.25f) {
            progressAnim.snapTo(target)
        } else {
            progressAnim.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = 320, easing = LinearEasing),
            )
        }
    }

    val cardInteraction = remember { MutableInteractionSource() }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .pressScale(interactionSource = cardInteraction, pressedScale = 0.982f)
            .clip(MaterialTheme.shapes.medium)
            .pointerInput(swipeThresholdPx, maxVisualDragPx) {
                var dragPx = 0f
                var crossedThreshold = false
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragPx = 0f
                        crossedThreshold = false
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        dragPx = (dragPx + dragAmount * 0.72f)
                            .coerceIn(-maxVisualDragPx, maxVisualDragPx)
                        val nowCrossed = abs(dragPx) >= swipeThresholdPx
                        if (nowCrossed && !crossedThreshold) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        crossedThreshold = nowCrossed
                        val target = dragPx
                        coroutineScope.launch { dragOffsetX.snapTo(target) }
                    },
                    onDragCancel = {
                        dragPx = 0f
                        crossedThreshold = false
                        coroutineScope.launch {
                            dragOffsetX.animateTo(0f, animationSpec = ExpressiveMotion.spatialSpring())
                        }
                    },
                    onDragEnd = {
                        val total = dragPx
                        dragPx = 0f
                        crossedThreshold = false
                        when {
                            total <= -swipeThresholdPx -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                lastSkipDirection = 1
                                latestOnSkipNext()
                            }

                            total >= swipeThresholdPx -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                lastSkipDirection = -1
                                latestOnSkipPrevious()
                            }
                        }
                        coroutineScope.launch {
                            dragOffsetX.animateTo(0f, animationSpec = ExpressiveMotion.spatialSpring())
                        }
                    },
                )
            }
            .clickable(
                interactionSource = cardInteraction,
                indication = LocalIndication.current,
                onClick = onExpand,
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (isLeftHanded) 6.dp else 10.dp,
                        end = if (isLeftHanded) 10.dp else 6.dp,
                        top = 8.dp,
                        bottom = 6.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLeftHanded) {
                    MiniPlayerPlayPauseButton(
                        isPlaying = state.isPlaying,
                        isBuffering = state.isBuffering,
                        onClick = onTogglePlayPause,
                    )
                    if (!track.isLocalOnly) {
                        AnimatedSaveIconButton(
                            isSaved = isTrackSaved,
                            onClick = onSaveOrAddToPlaylist,
                            iconSize = 24.dp,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                } else {
                    MiniPlayerArtwork(
                        track = track,
                        lastSkipDirection = lastSkipDirection,
                        dragOffsetX = dragOffsetX,
                        maxVisualDragPx = maxVisualDragPx,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }

                AnimatedContent(
                    targetState = track,
                    contentKey = { it.id },
                    transitionSpec = {
                        val dir = lastSkipDirection
                        (fadeIn(tween(200)) + slideInHorizontally(ExpressiveMotion.spatialSpring()) { dir * it / 4 }) togetherWith
                            (fadeOut(tween(140)) + slideOutHorizontally(tween(140, easing = FastOutSlowInEasing)) { -dir * it / 4 })
                    },
                    label = "mini_player_track_text",
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            translationX = dragOffsetX.value
                            alpha = 1f - (abs(dragOffsetX.value) / maxVisualDragPx) * 0.35f
                        },
                ) { displayedTrack ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = displayedTrack.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = displayedTrack.artistName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isLeftHanded) {
                    Spacer(modifier = Modifier.width(10.dp))
                    MiniPlayerArtwork(
                        track = track,
                        lastSkipDirection = lastSkipDirection,
                        dragOffsetX = dragOffsetX,
                        maxVisualDragPx = maxVisualDragPx,
                    )
                } else {
                    if (!track.isLocalOnly) {
                        AnimatedSaveIconButton(
                            isSaved = isTrackSaved,
                            onClick = onSaveOrAddToPlaylist,
                            iconSize = 24.dp,
                        )
                    }
                    MiniPlayerPlayPauseButton(
                        isPlaying = state.isPlaying,
                        isBuffering = state.isBuffering,
                        onClick = onTogglePlayPause,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progressAnim.value },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                strokeCap = StrokeCap.Round,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

@Composable
private fun MiniPlayerArtwork(
    track: Track,
    lastSkipDirection: Int,
    dragOffsetX: Animatable<Float, *>,
    maxVisualDragPx: Float,
) {
    AnimatedContent(
        targetState = track,
        contentKey = { it.id },
        transitionSpec = {
            val dir = lastSkipDirection
            (fadeIn(tween(180)) + slideInHorizontally(ExpressiveMotion.spatialSpring()) { dir * it / 2 }) togetherWith
                (fadeOut(tween(140)) + slideOutHorizontally(tween(140)) { -dir * it / 2 })
        },
        label = "mini_player_artwork",
        modifier = Modifier.graphicsLayer {
            translationX = dragOffsetX.value * 0.45f
            alpha = 1f - (abs(dragOffsetX.value) / maxVisualDragPx) * 0.25f
        },
    ) { displayedTrack ->
        ArtworkCard(
            imageUrl = displayedTrack.artworkUrl,
            contentDescription = displayedTrack.albumName,
            shape = MaterialTheme.shapes.extraSmall,
            fallbackIconSize = 20.dp,
            modifier = Modifier.size(44.dp),
        )
    }
}

@Composable
private fun MiniPlayerPlayPauseButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = Modifier.pressScale(interactionSource = interactionSource, pressedScale = 0.85f),
    ) {
        AnimatedPlayPauseIcon(
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            tint = MaterialTheme.colorScheme.onSurface,
            iconSize = 24.dp,
            spinnerSize = 22.dp,
            spinnerStrokeWidth = 2.dp,
        )
    }
}
