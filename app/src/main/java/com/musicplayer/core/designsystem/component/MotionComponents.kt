package com.musicplayer.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.musicplayer.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.sin

/**
 * Provides whether audio playback is currently actively playing (as opposed to paused),
 * allowing list equalizers and visual indicators to animate only while music is playing.
 */
val LocalIsPlaybackPlaying = compositionLocalOf { false }

/**
 * Shared Material 3 Expressive motion specs used across the app for cohesive, playful,
 * and responsive physics.
 */
object ExpressiveMotion {
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

    fun <T> spatialSpring() = spring<T>(
        dampingRatio = 0.74f,
        stiffness = 380f,
    )

    fun <T> snappySpring() = spring<T>(
        dampingRatio = 0.56f,
        stiffness = 560f,
    )

    fun <T> gentleSpring() = spring<T>(
        dampingRatio = 0.84f,
        stiffness = 280f,
    )

    fun <T> playfulOvershoot() = spring<T>(
        dampingRatio = 0.48f,
        stiffness = 480f,
    )
}

/**
 * Zero-recomposition [ModifierNodeElement] that applies a tactile springy press scale in the
 * graphics-layer phase without `Modifier.composed` subcomposition overhead, keeping scrolling
 * lists butter-smooth at 90/120 FPS.
 */
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
): Modifier = this.then(
    PressScaleNodeElement(
        interactionSource = interactionSource,
        pressedScale = pressedScale,
        enabled = enabled,
    ),
)

private data class PressScaleNodeElement(
    val interactionSource: InteractionSource,
    val pressedScale: Float,
    val enabled: Boolean,
) : ModifierNodeElement<PressScaleNode>() {
    override fun create(): PressScaleNode = PressScaleNode(
        interactionSource = interactionSource,
        pressedScale = pressedScale,
        enabled = enabled,
    )

    override fun update(node: PressScaleNode) {
        node.updateParams(
            interactionSource = interactionSource,
            pressedScale = pressedScale,
            enabled = enabled,
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
        properties["pressedScale"] = pressedScale
        properties["enabled"] = enabled
    }
}

private class PressScaleNode(
    private var interactionSource: InteractionSource,
    private var pressedScale: Float,
    private var enabled: Boolean,
) : Modifier.Node(), LayoutModifierNode {

    private val scaleAnim = Animatable(1f)
    private var collectJob: Job? = null
    private var activePressCount = 0

    override fun onAttach() {
        activePressCount = 0
        if (scaleAnim.value != 1f) {
            coroutineScope.launch { scaleAnim.snapTo(1f) }
        }
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        activePressCount = 0
    }

    override fun onReset() {
        collectJob?.cancel()
        collectJob = null
        activePressCount = 0
    }

    fun updateParams(
        interactionSource: InteractionSource,
        pressedScale: Float,
        enabled: Boolean,
    ) {
        val sourceChanged = this.interactionSource !== interactionSource
        this.interactionSource = interactionSource
        this.pressedScale = pressedScale
        this.enabled = enabled

        if (!enabled && activePressCount > 0) {
            activePressCount = 0
            animateToResting()
        }
        if (sourceChanged && isAttached) {
            activePressCount = 0
            animateToResting()
            startCollecting()
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        val source = interactionSource
        collectJob = coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        activePressCount += 1
                        if (enabled && activePressCount == 1) {
                            launch {
                                scaleAnim.animateTo(
                                    targetValue = pressedScale,
                                    animationSpec = ExpressiveMotion.snappySpring(),
                                )
                            }
                        }
                    }

                    is PressInteraction.Release,
                    is PressInteraction.Cancel,
                    -> {
                        activePressCount = (activePressCount - 1).coerceAtLeast(0)
                        if (activePressCount == 0) {
                            animateToResting()
                        }
                    }
                }
            }
        }
    }

    private fun animateToResting() {
        if (!isAttached) return
        coroutineScope.launch {
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = ExpressiveMotion.snappySpring(),
            )
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnim.value
                scaleX = s
                scaleY = s
            }
        }
    }
}

/**
 * Clickable modifier with built-in zero-recomposition springy press-scale feedback.
 * Pass [shape] so clipping applies inside the scaled graphics layer and never chops off
 * the spring overshoot rebound.
 */
@Composable
fun Modifier.bouncyClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    shape: Shape? = null,
    onClick: () -> Unit,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .pressScale(
            interactionSource = interactionSource,
            pressedScale = pressedScale,
            enabled = enabled,
        )
        .then(if (shape != null) Modifier.clip(shape) else Modifier)
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = onClick,
        )
}

/**
 * Pure math helpers for [AnimatedEqualizerBars] so bar heights can be unit-tested.
 */
object EqualizerBarMath {
    private val PHASE_OFFSETS = floatArrayOf(0f, 2.0943952f, 4.1887903f)
    // Strictly integer harmonics so f(2π) == f(0) with zero seam jump on infinite loop restart
    private val FREQ_MULTIPLIERS = floatArrayOf(1f, 2f, 1f)
    private val HARMONIC_MULTIPLIERS = floatArrayOf(2f, 3f, 3f)
    private val RESTING_HEIGHTS = floatArrayOf(0.32f, 0.52f, 0.28f)

    /**
     * Returns a normalized bar height in [0.22f, 1.0f] for the given [barIndex] (0..2),
     * continuous animation [phaseRadians], and [energy] in [0f, 1f] (0 = paused, 1 = playing).
     */
    fun barHeightFraction(
        barIndex: Int,
        phaseRadians: Float,
        energy: Float,
    ): Float {
        val safeIndex = barIndex.coerceIn(0, 2)
        val clampedEnergy = energy.coerceIn(0f, 1f)
        val waveA = sin(phaseRadians * FREQ_MULTIPLIERS[safeIndex] + PHASE_OFFSETS[safeIndex])
        val waveB = sin(phaseRadians * HARMONIC_MULTIPLIERS[safeIndex] + PHASE_OFFSETS[safeIndex] * 1.7f)
        val dynamicNormalized = (0.5f + 0.34f * waveA + 0.16f * waveB).coerceIn(0.22f, 1f)
        val resting = RESTING_HEIGHTS[safeIndex]
        return resting + (dynamicNormalized - resting) * clampedEnergy
    }
}

/**
 * Compact 3-bar equalizer indicator that dances smoothly in the draw phase (0 recompositions
 * per frame) while [isAnimating] is true and settles smoothly from its current phase when paused.
 */
@Composable
fun AnimatedEqualizerBars(
    isAnimating: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    barCount: Int = 3,
) {
    var reducedMotion by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        reducedMotion = scale == 0f
    }

    val effectiveAnimating = isAnimating && !reducedMotion
    val energyState = animateFloatAsState(
        targetValue = if (effectiveAnimating) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "eq_energy",
    )

    val lastPhaseRef = remember { floatArrayOf(0f) }
    val phaseState = if (effectiveAnimating) {
        val transition = rememberInfiniteTransition(label = "eq_bars_transition")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "eq_phase",
        )
    } else {
        null
    }

    Canvas(modifier = modifier.size(16.dp)) {
        val count = barCount.coerceIn(1, 3)
        val spacing = size.width * 0.14f
        val barWidth = (size.width - spacing * (count - 1)) / count
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val phaseRadians = if (phaseState != null) {
            phaseState.value.also { lastPhaseRef[0] = it }
        } else {
            lastPhaseRef[0]
        }
        val energy = energyState.value

        for (i in 0 until count) {
            val fraction = EqualizerBarMath.barHeightFraction(
                barIndex = i,
                phaseRadians = phaseRadians,
                energy = energy,
            )
            val barHeight = (size.height * fraction).coerceAtLeast(barWidth)
            val x = i * (barWidth + spacing)
            val y = size.height - barHeight
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = corner,
            )
        }
    }
}

/**
 * Playful animated save / add-to-playlist button with springy scale overshoot,
 * draw-phase radiating celebration ring on save, and smooth tint transition.
 */
@Composable
fun AnimatedSaveIconButton(
    isSaved: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
) {
    AnimatedBurstToggleIconButton(
        isActive = isSaved,
        activeIcon = Icons.Rounded.CheckCircle,
        inactiveIcon = Icons.Rounded.AddCircleOutline,
        contentDescription = stringResource(R.string.playlist_save_to),
        onClick = onClick,
        modifier = modifier,
        iconSize = iconSize,
        burstPeakScale = 1.24f,
        pressedScale = 0.86f,
    )
}

/**
 * Playful animated Favorite heart button with spring pop, draw-phase radiating ring burst on like,
 * and smooth tint transition for album and artist detail headers.
 */
@Composable
fun AnimatedFavoriteIconButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
) {
    AnimatedBurstToggleIconButton(
        isActive = isFavorite,
        activeIcon = Icons.Rounded.Favorite,
        inactiveIcon = Icons.Rounded.FavoriteBorder,
        contentDescription = stringResource(
            if (isFavorite) R.string.favorite_remove else R.string.favorite_add,
        ),
        onClick = onClick,
        modifier = modifier,
        iconSize = iconSize,
        burstPeakScale = 1.28f,
        pressedScale = 0.85f,
    )
}

/**
 * Shared lightweight toggle icon button with spring overshoot + radiating draw-phase ring on
 * activation and guaranteed state reset on rapid de-activation.
 */
@Composable
private fun AnimatedBurstToggleIconButton(
    isActive: Boolean,
    activeIcon: ImageVector,
    inactiveIcon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    burstPeakScale: Float = 1.24f,
    pressedScale: Float = 0.86f,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val popScale = remember { Animatable(1f) }
    val ringProgress = remember { Animatable(0f) }
    var previousActive by remember { mutableStateOf(isActive) }

    LaunchedEffect(isActive) {
        if (isActive && !previousActive) {
            previousActive = true
            launch {
                popScale.snapTo(0.74f)
                popScale.animateTo(
                    targetValue = burstPeakScale,
                    animationSpec = spring(dampingRatio = 0.42f, stiffness = 620f),
                )
                popScale.animateTo(
                    targetValue = 1f,
                    animationSpec = ExpressiveMotion.snappySpring(),
                )
            }
            launch {
                ringProgress.snapTo(0f)
                ringProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                )
            }
        } else {
            val wasActive = previousActive
            previousActive = isActive
            // Always clean up any interrupted burst animation so rapid toggles never freeze
            ringProgress.snapTo(0f)
            if (wasActive && !isActive) {
                popScale.snapTo(0.86f)
                popScale.animateTo(1f, animationSpec = ExpressiveMotion.snappySpring())
            } else if (popScale.value != 1f) {
                popScale.animateTo(1f, animationSpec = ExpressiveMotion.snappySpring())
            }
        }
    }

    val tint by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 200),
        label = "burst_toggle_tint",
    )
    val ringColor = MaterialTheme.colorScheme.primary

    IconButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = modifier.pressScale(interactionSource = interactionSource, pressedScale = pressedScale),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.drawBehind {
                val p = ringProgress.value
                if (p > 0f && p < 1f) {
                    val baseR = iconSize.toPx() * 0.42f
                    val radius = baseR + iconSize.toPx() * 0.44f * p
                    drawCircle(
                        color = ringColor.copy(alpha = (1f - p) * 0.55f),
                        radius = radius,
                        style = Stroke(width = (2.4.dp.toPx() * (1f - p * 0.65f)).coerceAtLeast(1f)),
                    )
                }
            },
        ) {
            Icon(
                imageVector = if (isActive) activeIcon else inactiveIcon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer {
                        val s = popScale.value
                        scaleX = s
                        scaleY = s
                    },
            )
        }
    }
}

private enum class PlayPauseVisualState {
    PLAYING,
    PAUSED,
    BUFFERING,
}

/**
 * Smooth animated Play / Pause / Buffering icon transition with scale + crossfade
 * and preserved accessibility semantics in all states including buffering.
 */
@Composable
fun AnimatedPlayPauseIcon(
    isPlaying: Boolean,
    isBuffering: Boolean,
    tint: Color,
    iconSize: Dp,
    spinnerSize: Dp = iconSize * 0.78f,
    spinnerStrokeWidth: Dp = 2.5.dp,
) {
    val playPauseDescription = stringResource(R.string.player_play_pause)
    val visualState = when {
        isBuffering -> PlayPauseVisualState.BUFFERING
        isPlaying -> PlayPauseVisualState.PLAYING
        else -> PlayPauseVisualState.PAUSED
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = playPauseDescription
        },
    ) {
        AnimatedContent(
            targetState = visualState,
            transitionSpec = {
                (fadeIn(tween(160)) + scaleIn(initialScale = 0.65f, animationSpec = ExpressiveMotion.snappySpring())) togetherWith
                    (fadeOut(tween(110)) + scaleOut(targetScale = 0.65f))
            },
            label = "play_pause_icon_transition",
        ) { state ->
            when (state) {
                PlayPauseVisualState.BUFFERING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(spinnerSize),
                        strokeWidth = spinnerStrokeWidth,
                        color = tint,
                    )
                }

                PlayPauseVisualState.PLAYING -> {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(iconSize),
                    )
                }

                PlayPauseVisualState.PAUSED -> {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}
