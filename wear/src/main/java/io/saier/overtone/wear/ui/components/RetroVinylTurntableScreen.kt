package io.saier.overtone.wear.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.CurvedDirection
import androidx.wear.compose.foundation.CurvedLayout
import androidx.wear.compose.foundation.CurvedModifier
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.foundation.curvedRow
import androidx.wear.compose.foundation.padding
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.curvedText
import coil3.compose.AsyncImage
import io.saier.overtone.wear.R
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.ui.theme.LocalOvertoneAccents
import io.saier.overtone.wear.ui.theme.OvertoneOledBlack
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * View 1 (Startscreen): High-performance Interactive Retro Vinyl Turntable for Pixel Watch 4.
 *
 * Performance Architecture:
 * - Zero 60Hz Compose recompositions: `vinylRotationDeg` is read strictly inside GPU
 *   `graphicsLayer { rotationZ = ... }` with an offscreen cached layer, while `nowEpochMs`
 *   ticks at 4Hz and is read strictly inside the Canvas draw phase.
 * - Direct Tap toggles Play/Pause (tonearm parks cleanly off the platter / resumes on groove).
 * - Rotational finger drag scrubs forward/backward live through the song.
 */
@Composable
fun RetroVinylTurntableScreen(
    playback: WearPlaybackState,
    artworkBitmap: Bitmap?,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val latestPlayback by rememberUpdatedState(playback)
    val latestTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestSeekTo by rememberUpdatedState(onSeekTo)

    // State objects read ONLY in draw/graphicsLayer phases to guarantee 0 recompositions/sec!
    val vinylRotationState = remember { mutableFloatStateOf(0f) }
    val progressClockMsState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isScrubbing by remember { mutableStateOf(false) }
    val scrubPreviewPositionMsState = remember { mutableLongStateOf(0L) }

    // 60fps GPU-only platter rotation loop (reads/writes ONLY vinylRotationState -> no recomposition!)
    LaunchedEffect(playback.isPlaying, playback.hasActiveTrack, isScrubbing) {
        if (!playback.isPlaying || !playback.hasActiveTrack || isScrubbing) return@LaunchedEffect
        var lastFrameNanos = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastFrameNanos).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
            lastFrameNanos = now
            vinylRotationState.floatValue = (vinylRotationState.floatValue + dtSec * 42f) % 360f
        }
    }

    // Lightweight 4Hz progress clock for tonearm & outer progress bar (read strictly in Canvas draw phase!)
    LaunchedEffect(playback.isPlaying, playback.hasActiveTrack, playback.trackId, playback.positionUpdatedAtEpochMs, isScrubbing) {
        progressClockMsState.longValue = System.currentTimeMillis()
        if (!playback.isPlaying || !playback.hasActiveTrack || isScrubbing) return@LaunchedEffect
        while (isActive) {
            delay(250L)
            progressClockMsState.longValue = System.currentTimeMillis()
        }
    }

    val tonearmEngagementState = animateFloatAsState(
        targetValue = if ((playback.isPlaying || isScrubbing) && playback.hasActiveTrack) 1f else 0f,
        animationSpec = tween(durationMillis = 440, easing = LinearOutSlowInEasing),
        label = "tonearmEngagement",
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val dynamicAccents = LocalOvertoneAccents.current
    val nothingPlayingLabel = stringResource(R.string.vinyl_nothing_playing)
    val (titlePart, artistPart) = remember(playback.title, playback.artistName) {
        formatCurvedTitleAndArtist(
            title = playback.title,
            artist = playback.artistName,
        )
    }

    val bottomGapHalfDeg = remember(playback.hasActiveTrack, titlePart, artistPart, nothingPlayingLabel) {
        val displayedChars = if (playback.hasActiveTrack) {
            titlePart.length + if (artistPart.isNotBlank()) artistPart.length + 3 else 0
        } else {
            nothingPlayingLabel.length
        }
        ((displayedChars * 2.70f) / 2f + 6.5f).coerceIn(18f, 50f)
    }

    // Pure draw-phase progress provider lambda (never triggers recomposition!)
    val progressProvider: () -> Float = {
        val pb = latestPlayback
        if (!pb.hasActiveTrack || pb.durationMs <= 0L) {
            0f
        } else if (isScrubbing) {
            (scrubPreviewPositionMsState.longValue.toFloat() / pb.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            pb.progressFraction(progressClockMsState.longValue)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(OvertoneOledBlack)
            .testTag("vinyl_start_screen")
            .pointerInput(Unit) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val touchSlopPx = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val downTimeMs = down.uptimeMillis
                    var prevAngleDeg = polarAngleDeg(center, downPos)
                    var gestureState = VinylGestureState.UNDECIDED
                    var scrubPosMs = 0L
                    var lastHapticBucket = -1L

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                            ?: break

                        if (!change.pressed) {
                            when (gestureState) {
                                VinylGestureState.UNDECIDED -> {
                                    change.consume()
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestTogglePlayPause()
                                }

                                VinylGestureState.SCRUBBING -> {
                                    change.consume()
                                    isScrubbing = false
                                    latestSeekTo(scrubPosMs)
                                }

                                VinylGestureState.PASS_TO_PAGER -> Unit
                            }
                            break
                        }

                        val dx = change.position.x - downPos.x
                        val dy = change.position.y - downPos.y
                        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

                        if (gestureState == VinylGestureState.UNDECIDED) {
                            if (dist >= touchSlopPx) {
                                val heldLongEnough = (change.uptimeMillis - downTimeMs) >= 150L
                                val isHorizontalOrCircular = abs(dx) >= abs(dy) * 0.85f
                                val canScrub = latestPlayback.hasActiveTrack && latestPlayback.durationMs > 0L

                                if (canScrub && (isHorizontalOrCircular || heldLongEnough)) {
                                    gestureState = VinylGestureState.SCRUBBING
                                    isScrubbing = true
                                    scrubPosMs = latestPlayback.interpolatedPositionMs(System.currentTimeMillis())
                                    scrubPreviewPositionMsState.longValue = scrubPosMs
                                    lastHapticBucket = scrubPosMs / 5_000L
                                    prevAngleDeg = polarAngleDeg(center, change.position)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    change.consume()
                                } else {
                                    gestureState = VinylGestureState.PASS_TO_PAGER
                                }
                            }
                        } else if (gestureState == VinylGestureState.SCRUBBING) {
                            change.consume()
                            val currentAngle = polarAngleDeg(center, change.position)
                            val deltaDeg = shortestSignedAngleDelta(prevAngleDeg, currentAngle)
                            prevAngleDeg = currentAngle

                            if (abs(deltaDeg) > 0.1f) {
                                vinylRotationState.floatValue =
                                    (vinylRotationState.floatValue + deltaDeg + 360f) % 360f
                                val durationMs = latestPlayback.durationMs.coerceAtLeast(1_000L)
                                val msPerRevolution = (durationMs * 0.22f).coerceIn(20_000f, 45_000f)
                                val deltaMs = ((deltaDeg / 360f) * msPerRevolution).toLong()
                                scrubPosMs = (scrubPosMs + deltaMs).coerceIn(0L, durationMs)
                                scrubPreviewPositionMsState.longValue = scrubPosMs

                                val bucket = scrubPosMs / 5_000L
                                if (bucket != lastHapticBucket) {
                                    lastHapticBucket = bucket
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                    }

                    if (isScrubbing) {
                        isScrubbing = false
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val screenDiameter = minOf(maxWidth, maxHeight)
        val vinylDiameter = screenDiameter * 0.805f
        val coverDiameter = vinylDiameter * 0.46f

        // 1. Two-segment outer progress bar (draw-phase progress read -> zero recomposition!)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bandThickness = 12.5.dp.toPx()
            val outerMargin = 3.5.dp.toPx()
            val inset = outerMargin + bandThickness / 2f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)

            val rightStart = -68f
            val rightEnd = (90f - bottomGapHalfDeg).coerceAtLeast(rightStart + 14f)
            val rightSweep = rightEnd - rightStart

            val leftStart = (90f + bottomGapHalfDeg).coerceAtMost(234f)
            val leftEnd = 248f
            val leftSweep = leftEnd - leftStart

            val trackColor = dynamicAccents.progressTrackColor
            val fillColor = if (isScrubbing) primaryColor else dynamicAccents.progressFillColor

            drawArc(
                color = trackColor,
                startAngle = rightStart,
                sweepAngle = rightSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = bandThickness, cap = StrokeCap.Round),
            )
            drawArc(
                color = trackColor,
                startAngle = leftStart,
                sweepAngle = leftSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = bandThickness, cap = StrokeCap.Round),
            )

            val clamped = progressProvider().coerceIn(0f, 1f)
            if (clamped > 0.002f) {
                val rightFraction = (clamped / 0.5f).coerceIn(0f, 1f)
                drawArc(
                    color = fillColor,
                    startAngle = rightStart,
                    sweepAngle = rightSweep * rightFraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = bandThickness, cap = StrokeCap.Round),
                )

                if (clamped > 0.5f) {
                    val leftFraction = ((clamped - 0.5f) / 0.5f).coerceIn(0f, 1f)
                    if (leftFraction > 0.004f) {
                        drawArc(
                            color = fillColor,
                            startAngle = leftStart,
                            sweepAngle = leftSweep * leftFraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = bandThickness, cap = StrokeCap.Round),
                        )
                    }
                }
            }
        }

        // 2. Vinyl platter + Cover rotated together in a single GPU-cached graphicsLayer!
        Box(
            modifier = Modifier.size(vinylDiameter),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                        rotationZ = vinylRotationState.floatValue
                    },
                contentAlignment = Alignment.Center,
            ) {
                VinylGroovesCanvas(
                    primaryColor = primaryColor,
                    isScrubbing = isScrubbing,
                    modifier = Modifier.fillMaxSize(),
                )

                // Circular Album Cover centered cleanly inside the rotating GPU layer
                Box(
                    modifier = Modifier
                        .size(coverDiameter)
                        .clip(CircleShape)
                        .background(surfaceHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        artworkBitmap != null -> {
                            Image(
                                bitmap = artworkBitmap.asImageBitmap(),
                                contentDescription = playback.albumName.ifBlank { playback.title },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        !playback.artworkUrl.isNullOrBlank() -> {
                            AsyncImage(
                                model = playback.artworkUrl,
                                contentDescription = playback.albumName.ifBlank { playback.title },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        else -> {
                            DefaultResonanceLabel(modifier = Modifier.fillMaxSize())
                        }
                    }

                    VinylSpindleOverlay(modifier = Modifier.fillMaxSize())
                }
            }

            // Stationary diagonal ambient sheen across the spinning grooves
            StationaryVinylSheen(modifier = Modifier.fillMaxSize())
        }

        // 3. Full-screen Progress Tonearm (draw-phase reads -> zero recomposition!)
        FullScreenProgressTonearmOverlay(
            engagementProvider = { tonearmEngagementState.value },
            progressProvider = progressProvider,
            accentColor = primaryColor,
            modifier = Modifier.fillMaxSize(),
        )

        // 4. Floating live timestamp pill shown ONLY while DJ-scrubbing
        AnimatedVisibility(
            visible = isScrubbing && playback.hasActiveTrack,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 34.dp),
        ) {
            ScrubTimestampPill(
                positionMs = scrubPreviewPositionMsState.longValue,
                durationMs = playback.durationMs,
                accentColor = primaryColor,
            )
        }

        // 5. Curved standard Sans-Serif "Title · Artist" nestled tightly in the bottom gap
        CurvedLayout(
            anchor = 90f,
            angularDirection = CurvedDirection.Angular.CounterClockwise,
            modifier = Modifier
                .fillMaxSize()
                .testTag("vinyl_curved_title"),
        ) {
            curvedRow(
                modifier = CurvedModifier.padding(
                    outer = 4.5.dp,
                    inner = 0.dp,
                    before = 0.dp,
                    after = 0.dp,
                ),
            ) {
                if (playback.hasActiveTrack) {
                    curvedText(
                        text = titlePart,
                        style = CurvedTextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = dynamicAccents.titleColor,
                        ),
                    )
                    if (artistPart.isNotBlank()) {
                        curvedText(
                            text = "·",
                            modifier = CurvedModifier.padding(angular = 3.5.dp),
                            style = CurvedTextStyle(
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = primaryColor,
                            ),
                        )
                        curvedText(
                            text = artistPart,
                            style = CurvedTextStyle(
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Normal,
                                color = dynamicAccents.artistColor,
                            ),
                        )
                    }
                } else {
                    curvedText(
                        text = nothingPlayingLabel,
                        style = CurvedTextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = onSurfaceVariant.copy(alpha = 0.72f),
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun ScrubTimestampPill(
    positionMs: Long,
    durationMs: Long,
    accentColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("vinyl_scrub_time_pill"),
    ) {
        Text(
            text = "${formatDurationMmSs(positionMs)} / ${formatDurationMmSs(durationMs)}",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = accentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun VinylGroovesCanvas(
    primaryColor: Color,
    isScrubbing: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF1E2029),
                    Color(0xFF0C0D12),
                    Color(0xFF161822),
                    Color(0xFF0A0B10),
                ),
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )

        drawArc(
            brush = Brush.sweepGradient(
                0.00f to Color.Transparent,
                0.06f to Color.White.copy(alpha = 0.08f),
                0.12f to Color.Transparent,
                0.33f to Color.Transparent,
                0.36f to primaryColor.copy(alpha = 0.09f),
                0.40f to Color.Transparent,
                0.50f to Color.Transparent,
                0.56f to Color.White.copy(alpha = 0.07f),
                0.62f to Color.Transparent,
                1.00f to Color.Transparent,
                center = center,
            ),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = true,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
        )

        drawCircle(
            color = if (isScrubbing) primaryColor.copy(alpha = 0.55f) else Color(0x45FFFFFF),
            radius = radius - 1.dp.toPx(),
            center = center,
            style = Stroke(width = 1.dp.toPx()),
        )

        val strobeRadius = radius - 2.8.dp.toPx()
        for (i in 0 until 24) {
            val theta = (i * 15.0) * PI / 180.0
            val dotCenter = Offset(
                x = center.x + (cos(theta) * strobeRadius).toFloat(),
                y = center.y + (sin(theta) * strobeRadius).toFloat(),
            )
            val isCardinal = i % 6 == 0
            drawCircle(
                color = if (isCardinal) primaryColor.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f),
                radius = if (isCardinal) 1.3.dp.toPx() else 0.85.dp.toPx(),
                center = dotCenter,
            )
        }

        val innerGrooveStart = radius * 0.52f
        val outerGrooveEnd = radius * 0.93f
        val grooveCount = 14
        for (i in 0 until grooveCount) {
            val t = i.toFloat() / (grooveCount - 1)
            val r = innerGrooveStart + (outerGrooveEnd - innerGrooveStart) * t
            val alpha = if (i % 4 == 0) 0.16f else 0.065f
            drawCircle(
                color = Color.White.copy(alpha = alpha),
                radius = r,
                center = center,
                style = Stroke(width = 0.7.dp.toPx()),
            )
        }

        val markerR = radius * 0.74f
        drawArc(
            color = Color.White.copy(alpha = 0.22f),
            startAngle = 22f,
            sweepAngle = 28f,
            useCenter = false,
            topLeft = Offset(center.x - markerR, center.y - markerR),
            size = Size(markerR * 2f, markerR * 2f),
            style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
        )
        val innerMatrixR = radius * 0.515f
        drawArc(
            color = primaryColor.copy(alpha = 0.42f),
            startAngle = 200f,
            sweepAngle = 36f,
            useCenter = false,
            topLeft = Offset(center.x - innerMatrixR, center.y - innerMatrixR),
            size = Size(innerMatrixR * 2f, innerMatrixR * 2f),
            style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun StationaryVinylSheen(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawArc(
            brush = Brush.sweepGradient(
                0.00f to Color.Transparent,
                0.09f to Color.White.copy(alpha = 0.09f),
                0.18f to Color.Transparent,
                0.50f to Color.Transparent,
                0.59f to Color.White.copy(alpha = 0.08f),
                0.68f to Color.Transparent,
                1.00f to Color.Transparent,
                center = center,
            ),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = true,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
        )
    }
}

@Composable
private fun VinylSpindleOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f
        drawCircle(
            color = Color(0x45FFFFFF),
            radius = radius - 0.8.dp.toPx(),
            center = center,
            style = Stroke(width = 1.dp.toPx()),
        )
        drawCircle(
            color = Color(0x77000000),
            radius = 6.5.dp.toPx(),
            center = center,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFECEFF8), Color(0xFF7B8098)),
                center = Offset(center.x - 1.dp.toPx(), center.y - 1.dp.toPx()),
                radius = 4.6.dp.toPx(),
            ),
            radius = 4.2.dp.toPx(),
            center = center,
        )
        drawCircle(
            color = Color(0xFF141620),
            radius = 1.5.dp.toPx(),
            center = center,
        )
    }
}

private enum class VinylGestureState {
    UNDECIDED,
    SCRUBBING,
    PASS_TO_PAGER,
}

private fun polarAngleDeg(center: Offset, point: Offset): Float =
    (atan2((point.y - center.y).toDouble(), (point.x - center.x).toDouble()) * 180.0 / PI).toFloat()

private fun shortestSignedAngleDelta(fromDeg: Float, toDeg: Float): Float {
    var diff = (toDeg - fromDeg) % 360f
    if (diff > 180f) diff -= 360f
    if (diff < -180f) diff += 360f
    return diff
}

private fun formatDurationMmSs(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1_000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format("%d:%02d", minutes, seconds)
}

/**
 * Circular progress ring hugging the Pixel Watch 4 round display edge (used on View 2 Player Controls),
 * intentionally leaving a clean top window for Wear OS `TimeText`.
 */
@Composable
fun CircularClockNotchProgressRing(
    progress: Float,
    trackColor: Color,
    progressColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val strokePx = 3.2.dp.toPx()
        val inset = strokePx / 2f + 3.dp.toPx()
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        val topLeft = Offset(inset, inset)
        val startAngle = -60f
        val totalSweep = 300f

        drawArc(
            color = trackColor,
            startAngle = startAngle,
            sweepAngle = totalSweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )

        val clamped = progress.coerceIn(0f, 1f)
        if (clamped > 0.002f) {
            drawArc(
                color = progressColor,
                startAngle = startAngle,
                sweepAngle = totalSweep * clamped,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun DefaultResonanceLabel(modifier: Modifier = Modifier) {
    val accentColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            for (i in 1..4) {
                drawCircle(
                    color = accentColor.copy(alpha = 0.25f + i * 0.07f),
                    radius = maxR * (0.22f * i),
                    center = center,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null,
            tint = accentColor.copy(alpha = 0.7f),
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun FullScreenProgressTonearmOverlay(
    engagementProvider: () -> Float,
    progressProvider: () -> Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.minDimension
        val center = Offset(size.width / 2f, size.height / 2f)
        val engagement = engagementProvider()
        val clampedProgress = progressProvider().coerceIn(0f, 1f)

        val pivot = Offset(center.x + w * 0.46f, center.y - w * 0.43f)
        val mainArmLen = w * 0.365f
        val headLen = w * 0.105f

        val parkedAngle = 86f
        val playingAngle = 99.5f + (clampedProgress * 20.5f)
        val angleDeg = parkedAngle + (playingAngle - parkedAngle) * engagement

        val rad = angleDeg * PI / 180.0
        val elbow = Offset(
            x = pivot.x + (cos(rad) * mainArmLen).toFloat(),
            y = pivot.y + (sin(rad) * mainArmLen).toFloat(),
        )
        val headAngleRad = (angleDeg + 14f) * PI / 180.0
        val tip = Offset(
            x = elbow.x + (cos(headAngleRad) * headLen).toFloat(),
            y = elbow.y + (sin(headAngleRad) * headLen).toFloat(),
        )

        val shadowOffset = Offset(1.5.dp.toPx(), 2.dp.toPx())
        drawLine(
            color = Color(0x99000000),
            start = pivot + shadowOffset,
            end = elbow + shadowOffset,
            strokeWidth = 3.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color(0x99000000),
            start = elbow + shadowOffset,
            end = tip + shadowOffset,
            strokeWidth = 3.6.dp.toPx(),
            cap = StrokeCap.Round,
        )

        drawLine(
            color = Color(0xFFD2D6E4),
            start = pivot,
            end = elbow,
            strokeWidth = 2.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color(0xFFE7EAF5),
            start = elbow,
            end = tip,
            strokeWidth = 2.6.dp.toPx(),
            cap = StrokeCap.Round,
        )

        drawLine(
            color = Color(0xFF9EA5BE),
            start = elbow.lerp(tip, 0.32f),
            end = tip,
            strokeWidth = 5.6.dp.toPx(),
            cap = StrokeCap.Butt,
        )

        if (engagement > 0.35f) {
            drawCircle(
                color = accentColor.copy(alpha = 0.35f * engagement),
                radius = 4.dp.toPx(),
                center = tip,
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.95f * engagement),
                radius = 1.8.dp.toPx(),
                center = tip,
            )
        }
    }
}

private fun formatCurvedTitleAndArtist(title: String, artist: String): Pair<String, String> {
    val cleanTitle = title.trim()
    val cleanArtist = artist.trim()
    if (cleanArtist.isBlank()) {
        return cleanTitle.truncateForCurvedArc(24) to ""
    }
    val maxTotal = 28
    if (cleanTitle.length + cleanArtist.length + 3 <= maxTotal) {
        return cleanTitle to cleanArtist
    }
    val titleBudget = 15
    val artistBudget = 10
    return cleanTitle.truncateForCurvedArc(titleBudget) to cleanArtist.truncateForCurvedArc(artistBudget)
}

private fun String.truncateForCurvedArc(maxChars: Int): String {
    val trimmed = trim()
    if (trimmed.length <= maxChars) return trimmed
    return trimmed.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
}

private fun Offset.lerp(other: Offset, t: Float): Offset =
    Offset(x + (other.x - x) * t, y + (other.y - y) * t)
