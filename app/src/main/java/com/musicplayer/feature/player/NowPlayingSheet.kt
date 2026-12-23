package com.musicplayer.feature.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musicplayer.R
import com.musicplayer.core.common.Formatters
import com.musicplayer.core.database.entity.DownloadRecordEntity
import com.musicplayer.core.designsystem.component.AnimatedPlayPauseIcon
import com.musicplayer.core.designsystem.component.AnimatedSaveIconButton
import com.musicplayer.core.designsystem.component.ArtworkCard
import com.musicplayer.core.designsystem.component.ArtworkColorExtractor
import com.musicplayer.core.designsystem.component.ArtworkLightboxDialog
import com.musicplayer.core.designsystem.theme.LocalDarkTheme
import com.musicplayer.core.designsystem.component.ArtworkGlowCache
import com.musicplayer.core.designsystem.component.ArtworkGlowCacheEntry
import com.musicplayer.core.designsystem.component.ArtworkGlowPalette
import com.musicplayer.core.designsystem.component.ExpressiveMotion
import com.musicplayer.core.designsystem.component.LocalLeftHandedMode
import com.musicplayer.core.designsystem.component.SquigglyProgressSlider
import com.musicplayer.core.designsystem.component.pressScale
import com.musicplayer.core.model.AudioOutputQualityPolicy
import com.musicplayer.core.model.AudioOutputState
import com.musicplayer.core.model.DownloadQualityMode
import com.musicplayer.core.model.DownloadStatus
import com.musicplayer.core.model.LyricsParser
import com.musicplayer.core.model.StreamQualitySelection
import com.musicplayer.core.model.TrackLyrics
import com.musicplayer.player.PlaybackState
import com.musicplayer.player.RepeatMode
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val LIVE_LYRIC_TRANSITION_MS = 220
private const val ARTWORK_SWIPE_TRANSITION_MS = 220

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    state: PlaybackState,
    lyricsState: LyricsUiState,
    audioOutputState: AudioOutputState,
    hiResBluetoothDevices: Set<String>,
    downloadRecord: DownloadRecordEntity?,
    isTrackSaved: Boolean,
    isOffline: Boolean,
    onDismiss: () -> Unit,
    onPlayingFromAlbumClick: (String) -> Unit,
    onTrackTitleOrArtistClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSaveOrAddToPlaylist: () -> Unit,
    onToggleDownload: () -> Unit,
    onSelectStreamQuality: (StreamQualitySelection) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onOpenAudioOutput: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
) {
    val track = state.currentTrack ?: return
    val downloadStatus = downloadRecord?.status
    val isTrackDownloaded = track.isLocalOnly ||
        (downloadStatus == DownloadStatus.COMPLETED && !downloadRecord.mediaStoreUri.isNullOrBlank())
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var qualityMenuExpanded by remember(track.id) { mutableStateOf(false) }
    var showArtworkLightbox by remember(track.id) { mutableStateOf(false) }

    val loadedLyrics = lyricsState.lyrics?.takeIf { lyricsState.trackId == track.id && it.lines.isNotEmpty() }
    val hasLyrics = loadedLyrics != null || track.hasLyrics
    val syncedLyrics = loadedLyrics?.takeIf { it.isSynced }

    val activeOutput = audioOutputState.activeDevice
    val outputCaps = remember(activeOutput, hiResBluetoothDevices) {
        AudioOutputQualityPolicy.evaluate(activeOutput, hiResBluetoothDevices)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
    ) {
        var isDraggingSlider by remember(track.id) { mutableStateOf(false) }
        var sliderPosition by remember(track.id) { mutableFloatStateOf(0f) }
        val durationMs = state.durationMs.coerceAtLeast(1L)

        val context = LocalContext.current
        val isDarkTheme = LocalDarkTheme.current
        val fallbackGlowPrimary = MaterialTheme.colorScheme.primary
        val fallbackGlowSecondary = MaterialTheme.colorScheme.tertiary
        // Keep the previous cover's glow while the next tiny 64px sample loads so there is
        // never a double-flash through the fallback Material You color.
        var extractedGlow by remember {
            mutableStateOf<ArtworkGlowPalette?>(
                track.artworkUrl?.let { url ->
                    (ArtworkGlowCache.get(url, isDarkTheme) as? ArtworkGlowCacheEntry.Extracted)?.palette
                },
            )
        }
        LaunchedEffect(track.artworkUrl, isDarkTheme) {
            val url = track.artworkUrl
            if (url.isNullOrBlank()) {
                extractedGlow = null
                return@LaunchedEffect
            }
            when (val entry = ArtworkColorExtractor.loadForArtwork(context, url, isDarkTheme)) {
                is ArtworkGlowCacheEntry.Extracted -> extractedGlow = entry.palette
                ArtworkGlowCacheEntry.Monochrome -> extractedGlow = null
                null -> Unit
            }
        }
        val ambientPrimaryState = animateColorAsState(
            targetValue = extractedGlow?.primary ?: fallbackGlowPrimary,
            animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
            label = "ambient_glow_primary",
        )
        val ambientSecondaryState = animateColorAsState(
            targetValue = extractedGlow?.secondary ?: fallbackGlowSecondary,
            animationSpec = tween(durationMillis = 720, easing = FastOutSlowInEasing),
            label = "ambient_glow_secondary",
        )
        val glowIntensityState = animateFloatAsState(
            targetValue = if (state.isPlaying) 1f else 0.42f,
            animationSpec = ExpressiveMotion.gentleSpring(),
            label = "ambient_glow_intensity",
        )
        val artworkElevationState = animateDpAsState(
            targetValue = if (state.isPlaying) 6.dp else 2.dp,
            animationSpec = ExpressiveMotion.gentleSpring(),
            label = "artwork_layer_elevation",
        )
        val artworkShape = MaterialTheme.shapes.large

        val highFormatLabel = Formatters.formatAudioQualityBadge(
            container = track.container,
            codec = track.codec,
            bitrate = track.bitrate,
            sampleRate = track.sampleRate,
            bitDepth = track.bitDepth,
            isLocal = false,
        )
        val localFormatLabel = when {
            downloadRecord?.qualityMode == DownloadQualityMode.MP3 ->
                "MP3 • ${downloadRecord.bitrateKbps ?: 320} kbps • Local"
            else -> "$highFormatLabel • Local"
        }

        val qualityBadge = when {
            state.isLocalPlayback && state.transcodedBitrateKbps != null -> {
                "MP3 • ${state.transcodedBitrateKbps} kbps • Local"
            }

            state.transcodedBitrateKbps != null && !state.isLocalPlayback -> {
                "MP3 • ${state.transcodedBitrateKbps} kbps"
            }

            else -> {
                Formatters.formatAudioQualityBadge(
                    container = track.container,
                    codec = track.codec,
                    bitrate = track.bitrate,
                    sampleRate = track.sampleRate,
                    bitDepth = track.bitDepth,
                    isLocal = state.isLocalPlayback,
                )
            }
        }

        val qualityMenu = remember(
            state.streamQualitySelection,
            qualityBadge,
            isTrackDownloaded,
            isOffline,
            highFormatLabel,
            localFormatLabel,
        ) {
            QualitySwitcherMenuBuilder.build(
                currentSelection = state.streamQualitySelection,
                currentActiveBadgeLabel = qualityBadge,
                isTrackDownloaded = isTrackDownloaded,
                isOffline = isOffline,
                highQualitySubtitle = highFormatLabel,
                localQualitySubtitle = localFormatLabel,
            )
        }

        val density = LocalDensity.current
        val haptic = LocalHapticFeedback.current
        val coroutineScope = rememberCoroutineScope()
        val swipeThresholdPx = with(density) { 72.dp.toPx() }
        val maxVisualDragPx = with(density) { 148.dp.toPx() }
        val swipeOffsetX = remember { Animatable(0f) }
        var lastSkipDirection by remember { mutableIntStateOf(1) }
        val latestOnSkipNext by rememberUpdatedState(onSkipNext)
        val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)

        val artworkPlaybackScaleState = animateFloatAsState(
            targetValue = if (state.isPlaying) 1f else 0.92f,
            animationSpec = ExpressiveMotion.gentleSpring(),
            label = "artwork_playback_scale",
        )
        val qualityChevronRotationState = animateFloatAsState(
            targetValue = if (qualityMenuExpanded) 180f else 0f,
            animationSpec = ExpressiveMotion.snappySpring(),
            label = "quality_chevron_rotation",
        )

        LaunchedEffect(track.id) {
            swipeOffsetX.snapTo(0f)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
                    // Layer 1: Soft Material 3 Expressive atmospheric wash; shader cached across
                    // intensity animations so only color/size changes rebuild the gradient.
                    val primaryGlow = ambientPrimaryState.value
                    val secondaryGlow = ambientSecondaryState.value
                    val radius = size.width * 0.92f
                    val primaryBrush = Brush.radialGradient(
                        colors = listOf(
                            primaryGlow,
                            primaryGlow.copy(alpha = 0.35f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.42f, size.height * 0.30f),
                        radius = radius,
                    )
                    val secondaryBrush = Brush.radialGradient(
                        colors = listOf(
                            secondaryGlow,
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.68f, size.height * 0.38f),
                        radius = radius * 0.78f,
                    )
                    onDrawBehind {
                        val intensity = glowIntensityState.value
                        val primaryAlpha = (if (isDarkTheme) 0.22f else 0.14f) * intensity
                        val secondaryAlpha = (if (isDarkTheme) 0.14f else 0.09f) * intensity
                        drawRect(brush = primaryBrush, alpha = primaryAlpha)
                        drawRect(brush = secondaryBrush, alpha = secondaryAlpha)
                    }
                }
                .statusBarsPadding()
                .navigationBarsPadding()
                .pointerInput(swipeThresholdPx, maxVisualDragPx) {
                    var dragPx = 0f
                    var crossedThreshold = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragPx = 0f
                            crossedThreshold = false
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            dragPx = (dragPx + dragAmount).coerceIn(-maxVisualDragPx, maxVisualDragPx)
                            val nowCrossed = abs(dragPx) >= swipeThresholdPx
                            if (nowCrossed && !crossedThreshold) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            crossedThreshold = nowCrossed
                            val target = dragPx
                            coroutineScope.launch { swipeOffsetX.snapTo(target) }
                        },
                        onDragCancel = {
                            dragPx = 0f
                            crossedThreshold = false
                            coroutineScope.launch {
                                swipeOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = ExpressiveMotion.spatialSpring(),
                                )
                            }
                        },
                        onDragEnd = {
                            val totalDrag = dragPx
                            dragPx = 0f
                            crossedThreshold = false
                            when {
                                totalDrag <= -swipeThresholdPx -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    lastSkipDirection = 1
                                    latestOnSkipNext()
                                }

                                totalDrag >= swipeThresholdPx -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    lastSkipDirection = -1
                                    latestOnSkipPrevious()
                                }
                            }
                            coroutineScope.launch {
                                swipeOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = ExpressiveMotion.spatialSpring(),
                                )
                            }
                        },
                    )
                }
                .padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.player_dismiss),
                        modifier = Modifier.size(30.dp),
                    )
                }
                val albumId = track.albumId
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .let { mod ->
                            if (!albumId.isNullOrBlank()) {
                                mod.clickable { onPlayingFromAlbumClick(albumId) }
                            } else {
                                mod
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.player_playing_from, track.albumName),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(modifier = Modifier.size(48.dp))
            }

            Spacer(modifier = Modifier.weight(0.45f))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawWithCache {
                        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
                        // Layer 2: Borderless dual-tone ambient glow halo hugging the floating album cover.
                        // Shaders are cached so swipe & play/pause intensity updates allocate zero objects.
                        val primaryGlow = ambientPrimaryState.value
                        val secondaryGlow = ambientSecondaryState.value
                        val baseRadius = size.minDimension * 0.78f
                        val primaryCenter = Offset(size.width * 0.45f, size.height * 0.48f)
                        val secondaryCenter = Offset(size.width * 0.60f, size.height * 0.56f)
                        val primaryBrush = Brush.radialGradient(
                            colors = listOf(
                                primaryGlow,
                                primaryGlow.copy(alpha = 0.40f),
                                Color.Transparent,
                            ),
                            center = primaryCenter,
                            radius = baseRadius,
                        )
                        val secondaryBrush = Brush.radialGradient(
                            colors = listOf(
                                secondaryGlow,
                                Color.Transparent,
                            ),
                            center = secondaryCenter,
                            radius = baseRadius * 0.84f,
                        )
                        onDrawBehind {
                            val intensity = glowIntensityState.value
                            val primaryBloom = (if (isDarkTheme) 0.44f else 0.30f) * intensity
                            val secondaryBloom = (if (isDarkTheme) 0.28f else 0.20f) * intensity
                            val swipeShiftX = swipeOffsetX.value * 0.45f
                            translate(left = swipeShiftX) {
                                drawCircle(
                                    brush = primaryBrush,
                                    radius = baseRadius,
                                    center = primaryCenter,
                                    alpha = primaryBloom,
                                )
                                drawCircle(
                                    brush = secondaryBrush,
                                    radius = baseRadius * 0.84f,
                                    center = secondaryCenter,
                                    alpha = secondaryBloom,
                                )
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = track,
                    contentKey = { it.id },
                    transitionSpec = {
                        val dir = lastSkipDirection
                        val slideIn = slideInHorizontally(
                            animationSpec = ExpressiveMotion.spatialSpring(),
                        ) { width -> dir * (width / 3) }
                        val slideOut = slideOutHorizontally(
                            animationSpec = tween(ARTWORK_SWIPE_TRANSITION_MS, easing = FastOutSlowInEasing),
                        ) { width -> -dir * (width / 3) }
                        (
                            (fadeIn(tween(ARTWORK_SWIPE_TRANSITION_MS)) + slideIn + scaleIn(initialScale = 0.92f, animationSpec = ExpressiveMotion.spatialSpring())) togetherWith
                                (fadeOut(tween(ARTWORK_SWIPE_TRANSITION_MS)) + slideOut + scaleOut(targetScale = 0.92f, animationSpec = tween(ARTWORK_SWIPE_TRANSITION_MS)))
                            ).using(SizeTransform(clip = false))
                    },
                    label = "now_playing_artwork_swipe",
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationX = swipeOffsetX.value
                            val dragFraction = (swipeOffsetX.value / maxVisualDragPx).coerceIn(-1f, 1f)
                            val progress = abs(dragFraction)
                            rotationZ = dragFraction * 4.5f
                            alpha = 1f - progress * 0.22f
                            val scale = artworkPlaybackScaleState.value * (1f - progress * 0.05f)
                            scaleX = scale
                            scaleY = scale
                        },
                ) { displayedTrack ->
                    // Layer 3: Elevated floating artwork card; shadow color & elevation are read in
                    // graphicsLayer so crossfade/elevation transitions cause zero recompositions.
                    ArtworkCard(
                        imageUrl = displayedTrack.artworkUrl,
                        contentDescription = displayedTrack.albumName,
                        shape = artworkShape,
                        fallbackIconSize = 72.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                            .graphicsLayer {
                                shadowElevation = artworkElevationState.value.toPx()
                                shape = artworkShape
                                clip = false
                                val shadowTint = ambientPrimaryState.value
                                ambientShadowColor = shadowTint
                                spotShadowColor = shadowTint
                            },
                        onClick = { showArtworkLightbox = true },
                    )
                }
            }

            if (syncedLyrics != null) {
                Spacer(modifier = Modifier.height(12.dp))
                NowPlayingLiveLyricsPill(
                    trackId = track.id,
                    syncedLyrics = syncedLyrics,
                    positionMs = state.positionMs,
                    durationMs = durationMs,
                    isPlaying = state.isPlaying,
                    isBuffering = state.isBuffering,
                    isDraggingSlider = isDraggingSlider,
                    sliderPosition = sliderPosition,
                    onOpenLyrics = onOpenLyrics,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            val hasQualityOptions = qualityMenu.autoOption != null || qualityMenu.options.isNotEmpty()
            Box {
                AssistChip(
                    onClick = { if (hasQualityOptions) qualityMenuExpanded = true },
                    label = {
                        Text(
                            text = qualityBadge,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.player_switch_quality),
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer { rotationZ = qualityChevronRotationState.value },
                        )
                    },
                )
                DropdownMenu(
                    expanded = qualityMenuExpanded,
                    onDismissRequest = { qualityMenuExpanded = false },
                ) {
                    qualityMenu.autoOption?.let { autoOpt ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = autoOpt.title,
                                        style = if (autoOpt.isSelected) {
                                            MaterialTheme.typography.labelLarge
                                        } else {
                                            MaterialTheme.typography.bodyLarge
                                        },
                                        color = if (autoOpt.isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = autoOpt.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (autoOpt.isSelected) Icons.Rounded.Check else Icons.Rounded.AutoMode,
                                    contentDescription = null,
                                    tint = if (autoOpt.isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            onClick = {
                                qualityMenuExpanded = false
                                onSelectStreamQuality(autoOpt.selection)
                            },
                        )
                        if (qualityMenu.options.isNotEmpty()) {
                            HorizontalDivider()
                        }
                    }

                    qualityMenu.options.forEach { option ->
                        val icon = when {
                            option.isSelected -> Icons.Rounded.Check
                            option.selection == StreamQualitySelection.LOCAL -> Icons.Rounded.DownloadDone
                            option.selection == StreamQualitySelection.HIGH -> Icons.Rounded.HighQuality
                            else -> Icons.Rounded.DataSaverOn
                        }
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = option.title,
                                        style = if (option.isSelected) {
                                            MaterialTheme.typography.labelLarge
                                        } else {
                                            MaterialTheme.typography.bodyLarge
                                        },
                                        color = if (option.isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = option.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (option.isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            onClick = {
                                qualityMenuExpanded = false
                                onSelectStreamQuality(option.selection)
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedContent(
                    targetState = track,
                    contentKey = { it.id },
                    transitionSpec = {
                        val dir = lastSkipDirection
                        val enter = fadeIn(tween(220)) + slideInHorizontally(
                            animationSpec = ExpressiveMotion.spatialSpring(),
                        ) { width -> dir * (width / 6) }
                        val exit = fadeOut(tween(150)) + slideOutHorizontally(
                            animationSpec = tween(160, easing = FastOutSlowInEasing),
                        ) { width -> -dir * (width / 6) }
                        enter togetherWith exit
                    },
                    label = "now_playing_track_info",
                    modifier = Modifier.weight(1f),
                ) { displayedTrack ->
                    val hasTrackLinks = !displayedTrack.albumId.isNullOrBlank() ||
                        displayedTrack.resolvedArtists.isNotEmpty()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .let { mod ->
                                if (hasTrackLinks) mod.clickable(onClick = onTrackTitleOrArtistClick) else mod
                            }
                            .padding(vertical = 2.dp),
                    ) {
                        Text(
                            text = displayedTrack.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = displayedTrack.artistName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // Local-only files are not Jellyfin downloads, so they have no download action.
                if (!track.isLocalOnly) {
                    val downloadInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleDownload()
                        },
                        interactionSource = downloadInteraction,
                        modifier = Modifier.pressScale(downloadInteraction, pressedScale = 0.86f),
                    ) {
                        AnimatedContent(
                            targetState = downloadStatus,
                            transitionSpec = {
                                (fadeIn(tween(180)) + scaleIn(initialScale = 0.65f, animationSpec = ExpressiveMotion.snappySpring())) togetherWith
                                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.65f))
                            },
                            label = "now_playing_download_icon",
                        ) { status ->
                            when (status) {
                                DownloadStatus.QUEUED,
                                DownloadStatus.DOWNLOADING,
                                DownloadStatus.TRANSCODING,
                                -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }

                                DownloadStatus.COMPLETED -> {
                                    Icon(
                                        imageVector = Icons.Rounded.DownloadDone,
                                        contentDescription = stringResource(R.string.download_remove),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }

                                DownloadStatus.FAILED -> {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = stringResource(R.string.action_retry),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }

                                null -> {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = stringResource(R.string.action_download),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (!track.isLocalOnly) {
                    AnimatedSaveIconButton(
                        isSaved = isTrackSaved,
                        onClick = onSaveOrAddToPlaylist,
                        iconSize = 26.dp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            NowPlayingProgressSection(
                trackId = track.id,
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                isPlaying = state.isPlaying,
                isBuffering = state.isBuffering,
                isDragging = isDraggingSlider,
                sliderPosition = sliderPosition,
                onValueChange = { fraction ->
                    isDraggingSlider = true
                    sliderPosition = fraction
                },
                onValueChangeFinished = { finalFraction ->
                    isDraggingSlider = false
                    if (state.durationMs > 0L) {
                        onSeekTo((finalFraction * state.durationMs).toLong())
                    }
                },
                onDragCancel = {
                    isDraggingSlider = false
                },
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TransportToggleButton(
                    icon = Icons.Rounded.Shuffle,
                    contentDescription = stringResource(R.string.player_shuffle),
                    active = state.shuffleEnabled,
                    onClick = onToggleShuffle,
                )

                val prevNudge = remember { Animatable(0f) }
                val prevInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        lastSkipDirection = -1
                        coroutineScope.launch {
                            prevNudge.snapTo(-7f)
                            prevNudge.animateTo(0f, animationSpec = ExpressiveMotion.playfulOvershoot())
                        }
                        onSkipPrevious()
                    },
                    interactionSource = prevInteraction,
                    modifier = Modifier
                        .size(52.dp)
                        .pressScale(prevInteraction, pressedScale = 0.86f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.player_previous),
                        modifier = Modifier
                            .size(36.dp)
                            .graphicsLayer { translationX = prevNudge.value.dp.toPx() },
                    )
                }

                NowPlayingPlayPauseButton(
                    isPlaying = state.isPlaying,
                    isBuffering = state.isBuffering,
                    onTogglePlayPause = onTogglePlayPause,
                )

                val nextNudge = remember { Animatable(0f) }
                val nextInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        lastSkipDirection = 1
                        coroutineScope.launch {
                            nextNudge.snapTo(7f)
                            nextNudge.animateTo(0f, animationSpec = ExpressiveMotion.playfulOvershoot())
                        }
                        onSkipNext()
                    },
                    interactionSource = nextInteraction,
                    modifier = Modifier
                        .size(52.dp)
                        .pressScale(nextInteraction, pressedScale = 0.86f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.player_next),
                        modifier = Modifier
                            .size(36.dp)
                            .graphicsLayer { translationX = nextNudge.value.dp.toPx() },
                    )
                }

                val repeatIcon = if (state.repeatMode == RepeatMode.ONE) {
                    Icons.Rounded.RepeatOne
                } else {
                    Icons.Rounded.Repeat
                }
                TransportToggleButton(
                    icon = repeatIcon,
                    contentDescription = stringResource(R.string.player_repeat),
                    active = state.repeatMode != RepeatMode.OFF,
                    onClick = onCycleRepeatMode,
                )
            }

            state.errorMessage?.let { err ->
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.weight(0.35f))

            // Spotify-style bottom utility bar: Output device on far left, Lyrics (when available) + Queue on far right
            // (Mirrored in Left-Handed Mode so Queue & Lyrics sit right under the left thumb)
            val isLeftHanded = LocalLeftHandedMode.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLeftHanded) {
                    IconButton(onClick = onOpenQueue) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = stringResource(R.string.queue_title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (hasLyrics) {
                        IconButton(onClick = onOpenLyrics) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = stringResource(R.string.lyrics_title),
                                tint = if (syncedLyrics != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(onClick = onOpenAudioOutput)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = audioOutputIcon(activeOutput.type),
                        contentDescription = stringResource(R.string.audio_output_title),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeOutput.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val bp = audioOutputState.bitPerfectStatus
                        val isBitPerfectActive = activeOutput.type == com.musicplayer.core.model.AudioOutputType.USB_AUDIO &&
                            bp.isActive
                        val outputSubtitle = if (isBitPerfectActive) {
                            val bpBadge = stringResource(R.string.audio_output_bit_perfect_badge)
                            val fmt = bp.formatLabel
                            if (fmt != null) {
                                "${outputCaps.codecLabel} • $bpBadge ($fmt)"
                            } else {
                                "${outputCaps.codecLabel} • $bpBadge"
                            }
                        } else {
                            "${outputCaps.codecLabel} • ${outputCaps.maxQualityLabel}"
                        }
                        Text(
                            text = outputSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isBitPerfectActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (!isLeftHanded) {
                    if (hasLyrics) {
                        IconButton(onClick = onOpenLyrics) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = stringResource(R.string.lyrics_title),
                                tint = if (syncedLyrics != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }

                    IconButton(onClick = onOpenQueue) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = stringResource(R.string.queue_title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showArtworkLightbox) {
        ArtworkLightboxDialog(
            url = track.artworkUrl,
            title = track.albumName.ifBlank { track.title },
            subtitle = track.artistName,
            onDismiss = { showArtworkLightbox = false },
        )
    }
}

@Composable
private fun TransportToggleButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val containerColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 220),
        label = "transport_toggle_container",
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        },
        animationSpec = tween(durationMillis = 220),
        label = "transport_toggle_content",
    )
    val dotScale by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = ExpressiveMotion.playfulOvershoot(),
        label = "transport_toggle_dot_scale",
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FilledTonalIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
            interactionSource = interactionSource,
            shape = CircleShape,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
            ),
            modifier = Modifier
                .size(44.dp)
                .pressScale(interactionSource = interactionSource, pressedScale = 0.86f),
        ) {
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    (fadeIn(tween(160)) + scaleIn(initialScale = 0.72f, animationSpec = ExpressiveMotion.snappySpring())) togetherWith
                        (fadeOut(tween(110)) + scaleOut(targetScale = 0.72f))
                },
                label = "transport_toggle_icon",
            ) { currentIcon ->
                Icon(
                    imageVector = currentIcon,
                    contentDescription = contentDescription,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(5.dp)
                .graphicsLayer {
                    scaleX = dotScale
                    scaleY = dotScale
                    alpha = dotScale.coerceIn(0f, 1f)
                }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

/**
 * Isolated morphing Play/Pause FAB so shape-morph frames only recompose this button.
 */
@Composable
private fun NowPlayingPlayPauseButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onTogglePlayPause: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val playInteraction = remember { MutableInteractionSource() }
    val playCornerRadius by animateDpAsState(
        targetValue = if (isPlaying) 22.dp else 34.dp,
        animationSpec = ExpressiveMotion.playfulOvershoot(),
        label = "play_button_shape_morph",
    )
    FilledIconButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onTogglePlayPause()
        },
        interactionSource = playInteraction,
        shape = RoundedCornerShape(playCornerRadius),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier
            .size(68.dp)
            .pressScale(playInteraction, pressedScale = 0.88f),
    ) {
        AnimatedPlayPauseIcon(
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            tint = MaterialTheme.colorScheme.onPrimary,
            iconSize = 36.dp,
            spinnerSize = 28.dp,
            spinnerStrokeWidth = 3.dp,
        )
    }
}

/**
 * Isolated progress section so frame-accurate 90/120Hz progress interpolation flows strictly
 * into [SquigglyProgressSlider]'s Canvas draw phase with zero parent recompositions per frame.
 */
@Composable
private fun NowPlayingProgressSection(
    trackId: String,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isDragging: Boolean,
    sliderPosition: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    onDragCancel: () -> Unit,
) {
    val safeDurationMs = durationMs.coerceAtLeast(1L)
    var anchorPlaybackMs by remember(trackId) { mutableLongStateOf(positionMs) }
    var anchorElapsedMs by remember(trackId) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val liveFractionState = remember(trackId) {
        mutableFloatStateOf(
            if (durationMs > 0L) (positionMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f) else 0f,
        )
    }

    LaunchedEffect(trackId, positionMs, durationMs, isPlaying, isBuffering) {
        anchorPlaybackMs = positionMs
        anchorElapsedMs = SystemClock.elapsedRealtime()
        if (!isDragging) {
            liveFractionState.floatValue = if (durationMs > 0L) {
                (positionMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        }
    }

    LaunchedEffect(trackId, isPlaying, isBuffering, isDragging, durationMs) {
        if (isDragging || !isPlaying || isBuffering || durationMs <= 0L) return@LaunchedEffect
        while (true) {
            withFrameMillis {
                val elapsed = (SystemClock.elapsedRealtime() - anchorElapsedMs).coerceAtLeast(0L)
                val interpolatedMs = (anchorPlaybackMs + elapsed).coerceIn(0L, safeDurationMs)
                liveFractionState.floatValue = (interpolatedMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
            }
        }
    }

    val displayedPositionMs = if (isDragging) {
        (sliderPosition * safeDurationMs).toLong()
    } else {
        positionMs
    }
    val formattedPosition = Formatters.formatDuration(displayedPositionMs)
    val formattedDuration = Formatters.formatDuration(durationMs)

    Column(modifier = Modifier.fillMaxWidth()) {
        SquigglyProgressSlider(
            valueProvider = { if (isDragging) sliderPosition else liveFractionState.floatValue },
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            resetKey = trackId,
            enabled = durationMs > 0L,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            onDragCancel = onDragCancel,
            formatTooltipTime = { fraction ->
                Formatters.formatDuration((fraction * safeDurationMs).toLong())
            },
            contentDescriptionText = stringResource(R.string.player_progress_slider),
            stateDescriptionText = "$formattedPosition / $formattedDuration",
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formattedPosition,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formattedDuration,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Isolated live synced lyrics pill so lyric line timing runs independently without causing
 * full-sheet recompositions in [NowPlayingSheet].
 */
@Composable
private fun NowPlayingLiveLyricsPill(
    trackId: String,
    syncedLyrics: TrackLyrics,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isDraggingSlider: Boolean,
    sliderPosition: Float,
    onOpenLyrics: () -> Unit,
) {
    var anchorPlaybackMs by remember(trackId) { mutableLongStateOf(positionMs) }
    var anchorElapsedMs by remember(trackId) { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    val leadTimeMs = if (isPlaying && !isBuffering && !isDraggingSlider) {
        LIVE_LYRIC_TRANSITION_MS.toLong()
    } else {
        0L
    }
    var targetLineIndex by remember(trackId) {
        mutableIntStateOf(
            LyricsParser.findActiveLineIndex(
                lines = syncedLyrics.lines,
                positionMs = positionMs,
                leadTimeMs = leadTimeMs,
            ).coerceAtLeast(0),
        )
    }

    // Sync anchor & non-playing / scrubbing line index without tearing down the frame loop
    LaunchedEffect(trackId, syncedLyrics, positionMs, isPlaying, isBuffering, isDraggingSlider, sliderPosition) {
        anchorPlaybackMs = positionMs
        anchorElapsedMs = SystemClock.elapsedRealtime()
        if (isDraggingSlider) {
            val dragMs = (sliderPosition * durationMs).toLong()
            targetLineIndex = LyricsParser.findActiveLineIndex(
                lines = syncedLyrics.lines,
                positionMs = dragMs,
                leadTimeMs = 0L,
            ).coerceAtLeast(0)
        } else if (!isPlaying || isBuffering) {
            targetLineIndex = LyricsParser.findActiveLineIndex(
                lines = syncedLyrics.lines,
                positionMs = positionMs,
                leadTimeMs = 0L,
            ).coerceAtLeast(0)
        }
    }

    // Continuous frame loop keyed WITHOUT positionMs so player ticks never cancel/restart it
    LaunchedEffect(trackId, syncedLyrics, isPlaying, isBuffering, isDraggingSlider, durationMs) {
        if (isDraggingSlider || !isPlaying || isBuffering) return@LaunchedEffect
        while (true) {
            withFrameMillis {
                val elapsed = (SystemClock.elapsedRealtime() - anchorElapsedMs).coerceAtLeast(0L)
                val liveMs = (anchorPlaybackMs + elapsed).coerceIn(0L, durationMs)
                val nextIndex = LyricsParser.findActiveLineIndex(
                    lines = syncedLyrics.lines,
                    positionMs = liveMs,
                    leadTimeMs = LIVE_LYRIC_TRANSITION_MS.toLong(),
                ).coerceAtLeast(0)
                if (nextIndex != targetLineIndex) {
                    targetLineIndex = nextIndex
                }
            }
        }
    }

    val pillInteraction = remember { MutableInteractionSource() }
    Surface(
        onClick = onOpenLyrics,
        interactionSource = pillInteraction,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.62f),
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(pillInteraction, pressedScale = 0.98f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = targetLineIndex,
                transitionSpec = {
                    val movingForward = targetState >= initialState
                    val fadeInSpec = fadeIn(
                        animationSpec = tween(
                            durationMillis = LIVE_LYRIC_TRANSITION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                    val fadeOutSpec = fadeOut(
                        animationSpec = tween(
                            durationMillis = LIVE_LYRIC_TRANSITION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                    )
                    val slideInSpec = slideInVertically(
                        animationSpec = tween(
                            durationMillis = LIVE_LYRIC_TRANSITION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                    ) { height -> if (movingForward) height / 3 else -height / 3 }
                    val slideOutSpec = slideOutVertically(
                        animationSpec = tween(
                            durationMillis = LIVE_LYRIC_TRANSITION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                    ) { height -> if (movingForward) -height / 3 else height / 3 }
                    (fadeInSpec + slideInSpec) togetherWith (fadeOutSpec + slideOutSpec)
                },
                label = "live_lyric_line",
            ) { lineIndex ->
                val line = syncedLyrics.lines.getOrNull(lineIndex)?.text.orEmpty()
                Text(
                    text = line,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
