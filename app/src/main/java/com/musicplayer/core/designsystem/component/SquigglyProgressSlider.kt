package com.musicplayer.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure math helpers for [SquigglyProgressSlider] so wave tapering, phase advancement,
 * and pointer-to-fraction conversion are deterministic and unit-tested.
 */
object SquigglySliderMath {
    private const val TWO_PI = (2.0 * PI).toFloat()

    /**
     * Converts a horizontal pointer position [xPx] inside a track spanning [startPx]..[endPx]
     * into a clamped progress fraction in [0f, 1f].
     */
    fun positionToFraction(
        xPx: Float,
        startPx: Float,
        endPx: Float,
    ): Float {
        val span = (endPx - startPx).coerceAtLeast(1f)
        return ((xPx - startPx) / span).coerceIn(0f, 1f)
    }

    /**
     * Advances wave phase by [deltaSeconds] at [angularVelocityRadPerSec], wrapping cleanly
     * into [0, 2π) so floating point precision never degrades during long playback sessions.
     */
    fun advancePhase(
        currentPhaseRad: Float,
        deltaSeconds: Float,
        angularVelocityRadPerSec: Float = 3.4f,
    ): Float {
        if (deltaSeconds <= 0f) return currentPhaseRad
        val next = (currentPhaseRad + deltaSeconds * angularVelocityRadPerSec) % TWO_PI
        return if (next < 0f) next + TWO_PI else next
    }

    /**
     * Smooth cosine ease envelope in [0f, 1f] that tapers wave amplitude gently at both the
     * start of the track and right before the thumb so there are never sharp corners.
     */
    fun envelopeWeight(
        xPx: Float,
        startPx: Float,
        activeEndPx: Float,
        fadeLengthPx: Float,
    ): Float {
        val activeSpan = activeEndPx - startPx
        if (activeSpan <= 0f) return 0f
        if (fadeLengthPx <= 0f) return 1f
        val effectiveFade = fadeLengthPx.coerceAtMost(activeSpan * 0.45f).coerceAtLeast(1f)
        val distFromStart = (xPx - startPx).coerceAtLeast(0f)
        val distFromEnd = (activeEndPx - xPx).coerceAtLeast(0f)
        val startFactor = smoothStep((distFromStart / effectiveFade).coerceIn(0f, 1f))
        val endFactor = smoothStep((distFromEnd / effectiveFade).coerceIn(0f, 1f))
        return (startFactor * endFactor).coerceIn(0f, 1f)
    }

    /**
     * Computes vertical displacement for a point [xPx] along the active played track.
     */
    fun waveOffsetY(
        xPx: Float,
        startPx: Float,
        activeEndPx: Float,
        wavelengthPx: Float,
        maxAmplitudePx: Float,
        amplitudeFactor: Float,
        phaseRad: Float,
        fadeLengthPx: Float,
    ): Float {
        if (amplitudeFactor <= 0.001f || maxAmplitudePx <= 0f || wavelengthPx <= 0f) return 0f
        val envelope = envelopeWeight(
            xPx = xPx,
            startPx = startPx,
            activeEndPx = activeEndPx,
            fadeLengthPx = fadeLengthPx,
        )
        if (envelope <= 0.001f) return 0f
        val theta = ((xPx - startPx) / wavelengthPx) * TWO_PI - phaseRad
        return sin(theta) * maxAmplitudePx * amplitudeFactor * envelope
    }

    private fun smoothStep(t: Float): Float = 0.5f - 0.5f * cos(t * PI.toFloat())
}

/**
 * Convenience overload taking a static [value] float.
 */
@Composable
fun SquigglyProgressSlider(
    value: Float,
    isPlaying: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
    resetKey: Any? = Unit,
    enabled: Boolean = true,
    isBuffering: Boolean = false,
    onDragCancel: () -> Unit = {},
    formatTooltipTime: ((Float) -> String)? = null,
    contentDescriptionText: String? = null,
    stateDescriptionText: String? = null,
    activeTrackColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
) {
    SquigglyProgressSlider(
        valueProvider = { value },
        isPlaying = isPlaying,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier,
        resetKey = resetKey,
        enabled = enabled,
        isBuffering = isBuffering,
        onDragCancel = onDragCancel,
        formatTooltipTime = formatTooltipTime,
        contentDescriptionText = contentDescriptionText,
        stateDescriptionText = stateDescriptionText,
        activeTrackColor = activeTrackColor,
        inactiveTrackColor = inactiveTrackColor,
        thumbColor = thumbColor,
    )
}

/**
 * Playful Material 3 Expressive media progress slider engineered for zero per-frame recompositions:
 * - Reads [valueProvider] and wave phase strictly inside the [Canvas] draw phase.
 * - Uses smooth quadratic Bezier smoothing across wave sample points and cached [Stroke] objects.
 * - Respects Android's [MotionDurationScale] (flattens cleanly when reduced motion is enabled).
 * - Handles drag cancellation and [resetKey] (e.g. track changes mid-drag) without stale seeks.
 */
@Composable
fun SquigglyProgressSlider(
    valueProvider: () -> Float,
    isPlaying: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
    resetKey: Any? = Unit,
    enabled: Boolean = true,
    isBuffering: Boolean = false,
    onDragCancel: () -> Unit = {},
    formatTooltipTime: ((Float) -> String)? = null,
    contentDescriptionText: String? = null,
    stateDescriptionText: String? = null,
    activeTrackColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    var isDragging by remember(resetKey) { mutableStateOf(false) }
    var dragFraction by remember(resetKey) { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableIntStateOf(0) }
    var reducedMotion by remember { mutableStateOf(false) }
    val wavePhaseState = remember { mutableFloatStateOf(0f) }

    val latestValueProvider by rememberUpdatedState(valueProvider)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)

    LaunchedEffect(Unit) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        reducedMotion = scale == 0f
    }

    val shouldAnimateWave = isPlaying && !isBuffering && !isDragging && !reducedMotion

    val amplitudeFactorState = animateFloatAsState(
        targetValue = if (shouldAnimateWave) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = 260f,
        ),
        label = "squiggly_amplitude",
    )

    // Advances wave phase strictly in mutableFloatStateOf (read only in Canvas draw phase -> 0 recompositions)
    LaunchedEffect(shouldAnimateWave, reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        if (!shouldAnimateWave && amplitudeFactorState.value <= 0.01f) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (shouldAnimateWave || amplitudeFactorState.value > 0.01f) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val amp = amplitudeFactorState.value
                    val speedScale = if (shouldAnimateWave) 1f else amp
                    wavePhaseState.floatValue = SquigglySliderMath.advancePhase(
                        currentPhaseRad = wavePhaseState.floatValue,
                        deltaSeconds = dt,
                        angularVelocityRadPerSec = 3.5f * speedScale,
                    )
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val thumbWidthState = animateDpAsState(
        targetValue = if (isDragging) 6.dp else 4.5.dp,
        animationSpec = ExpressiveMotion.snappySpring(),
        label = "squiggly_thumb_width",
    )
    val thumbHeightState = animateDpAsState(
        targetValue = if (isDragging) 26.dp else 18.dp,
        animationSpec = ExpressiveMotion.snappySpring(),
        label = "squiggly_thumb_height",
    )
    val activeStrokeWidthState = animateDpAsState(
        targetValue = if (isDragging) 4.6.dp else 3.6.dp,
        animationSpec = ExpressiveMotion.snappySpring(),
        label = "squiggly_stroke_width",
    )
    val haloRadiusState = animateDpAsState(
        targetValue = if (isDragging) 18.dp else 0.dp,
        animationSpec = ExpressiveMotion.spatialSpring(),
        label = "squiggly_halo_radius",
    )

    val horizontalInsetPx = with(density) { 8.dp.toPx() }
    val wavePath = remember { Path() }
    val strokeCache = remember { StrokeCache() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .onSizeChanged { trackWidthPx = it.width }
            .semantics(mergeDescendants = true) {
                val frac = (if (isDragging) dragFraction else latestValueProvider()).coerceIn(0f, 1f)
                if (contentDescriptionText != null) {
                    contentDescription = contentDescriptionText
                }
                if (stateDescriptionText != null) {
                    stateDescription = stateDescriptionText
                }
                progressBarRangeInfo = ProgressBarRangeInfo(frac, 0f..1f)
                if (enabled) {
                    setProgress { target ->
                        val clamped = target.coerceIn(0f, 1f)
                        latestOnValueChange(clamped)
                        latestOnValueChangeFinished(clamped)
                        true
                    }
                }
            }
            .pointerInput(horizontalInsetPx, resetKey, enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startPx = horizontalInsetPx
                    val endPx = (size.width - horizontalInsetPx).coerceAtLeast(startPx + 1f)
                    var latestFrac = SquigglySliderMath.positionToFraction(down.position.x, startPx, endPx)
                    isDragging = true
                    dragFraction = latestFrac
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnValueChange(latestFrac)

                    var completed = false
                    try {
                        completed = horizontalDrag(down.id) { change ->
                            if (change.positionChange() != Offset.Zero) {
                                change.consume()
                            }
                            latestFrac = SquigglySliderMath.positionToFraction(change.position.x, startPx, endPx)
                            dragFraction = latestFrac
                            latestOnValueChange(latestFrac)
                        }
                    } finally {
                        isDragging = false
                        if (!completed) {
                            latestOnDragCancel()
                        }
                    }

                    if (completed) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnValueChangeFinished(latestFrac)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp),
        ) {
            val clampedValue = (if (isDragging) dragFraction else latestValueProvider()).coerceIn(0f, 1f)
            val amplitudeFactor = amplitudeFactorState.value
            val wavePhaseRad = wavePhaseState.floatValue
            val centerY = size.height / 2f
            val startPx = horizontalInsetPx
            val endPx = (size.width - horizontalInsetPx).coerceAtLeast(startPx + 1f)
            val currentThumbX = startPx + (endPx - startPx) * clampedValue

            val thumbHalfW = thumbWidthState.value.toPx() / 2f
            val thumbGapPx = 6.dp.toPx()
            val activeEndPx = (currentThumbX - thumbHalfW - thumbGapPx).coerceAtLeast(startPx)
            val inactiveStartPx = (currentThumbX + thumbHalfW + thumbGapPx).coerceAtMost(endPx)
            val inactiveStrokePx = 3.4.dp.toPx()
            val activeStrokePx = activeStrokeWidthState.value.toPx()

            // Inactive track (right of thumb)
            if (inactiveStartPx < endPx) {
                drawLine(
                    color = inactiveTrackColor,
                    start = Offset(inactiveStartPx, centerY),
                    end = Offset(endPx, centerY),
                    strokeWidth = inactiveStrokePx,
                    cap = StrokeCap.Round,
                )
            }

            // Active track: smooth quadratic Bezier sine wave while playing, straight line when paused/dragging
            if (activeEndPx > startPx) {
                if (amplitudeFactor <= 0.005f) {
                    drawLine(
                        color = activeTrackColor,
                        start = Offset(startPx, centerY),
                        end = Offset(activeEndPx, centerY),
                        strokeWidth = activeStrokePx,
                        cap = StrokeCap.Round,
                    )
                } else {
                    val wavelengthPx = 28.dp.toPx()
                    val maxAmplitudePx = 3.4.dp.toPx()
                    val fadeLengthPx = 14.dp.toPx()
                    val stepPx = (wavelengthPx / 4.5f).coerceAtLeast(6f)

                    wavePath.reset()
                    wavePath.moveTo(startPx, centerY)

                    var prevX = startPx
                    var prevY = centerY
                    var x = startPx + stepPx
                    while (x < activeEndPx) {
                        val y = centerY + SquigglySliderMath.waveOffsetY(
                            xPx = x,
                            startPx = startPx,
                            activeEndPx = activeEndPx,
                            wavelengthPx = wavelengthPx,
                            maxAmplitudePx = maxAmplitudePx,
                            amplitudeFactor = amplitudeFactor,
                            phaseRad = wavePhaseRad,
                            fadeLengthPx = fadeLengthPx,
                        )
                        val midX = (prevX + x) * 0.5f
                        val midY = (prevY + y) * 0.5f
                        wavePath.quadraticTo(prevX, prevY, midX, midY)
                        prevX = x
                        prevY = y
                        x += stepPx
                    }
                    wavePath.quadraticTo(prevX, prevY, activeEndPx, centerY)

                    drawPath(
                        path = wavePath,
                        color = activeTrackColor,
                        style = strokeCache.get(activeStrokePx),
                    )
                }
            }

            // Tactile glow halo while dragging
            val haloPx = haloRadiusState.value.toPx()
            if (haloPx > 0.5f) {
                drawCircle(
                    color = thumbColor.copy(alpha = 0.16f),
                    radius = haloPx,
                    center = Offset(currentThumbX, centerY),
                )
            }

            // Material 3 Expressive vertical pill thumb
            val tW = thumbWidthState.value.toPx()
            val tH = thumbHeightState.value.toPx()
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(currentThumbX - tW / 2f, centerY - tH / 2f),
                size = Size(tW, tH),
                cornerRadius = CornerRadius(tW / 2f, tW / 2f),
            )
        }

        // Floating scrub timestamp pill above the thumb (absoluteOffset keeps LTR timeline alignment in RTL locales)
        if (formatTooltipTime != null && trackWidthPx > 0) {
            val bubbleHalfWidthPx = with(density) { 28.dp.toPx() }
            val offsetYPx = with(density) { (-34).dp.roundToPx() }
            val start = horizontalInsetPx
            val end = (trackWidthPx - horizontalInsetPx).coerceAtLeast(start + 1f)

            Box(
                modifier = Modifier
                    .align(AbsoluteAlignment.CenterLeft)
                    .absoluteOffset {
                        val thumbX = start + (end - start) * dragFraction.coerceIn(0f, 1f)
                        val clampedX = (thumbX - bubbleHalfWidthPx)
                            .coerceIn(0f, (trackWidthPx - bubbleHalfWidthPx * 2f).coerceAtLeast(0f))
                            .roundToInt()
                        IntOffset(clampedX, offsetYPx)
                    },
            ) {
                AnimatedVisibility(
                    visible = isDragging,
                    enter = fadeIn(tween(120)) + scaleIn(
                        initialScale = 0.72f,
                        animationSpec = ExpressiveMotion.snappySpring(),
                    ),
                    exit = fadeOut(tween(110)) + scaleOut(targetScale = 0.78f),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = CircleShape,
                        shadowElevation = 3.dp,
                    ) {
                        Text(
                            text = formatTooltipTime(dragFraction.coerceIn(0f, 1f)),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

private class StrokeCache {
    private var lastWidthPx: Float = -1f
    private var cached: Stroke = Stroke(width = 1f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun get(widthPx: Float): Stroke {
        if (abs(widthPx - lastWidthPx) > 0.05f) {
            lastWidthPx = widthPx
            cached = Stroke(
                width = widthPx,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
        }
        return cached
    }
}
