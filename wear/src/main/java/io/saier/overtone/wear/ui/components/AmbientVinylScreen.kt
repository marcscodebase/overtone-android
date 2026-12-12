package io.saier.overtone.wear.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.CurvedDirection
import androidx.wear.compose.foundation.CurvedLayout
import androidx.wear.compose.foundation.CurvedModifier
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.foundation.curvedRow
import androidx.wear.compose.foundation.padding
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import androidx.wear.compose.material3.curvedText
import androidx.wear.compose.material3.timeTextCurvedText
import coil3.compose.AsyncImage
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.ui.theme.LocalOvertoneAccents
import io.saier.overtone.wear.ui.theme.OvertoneOledBlack
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Low-power, burn-in-safe Always-On Ambient Mode view for Wear OS.
 *
 * Replaces the generic Wear OS blurred clock screensaver with a static, dimmed monochrome
 * vinyl platter (zero dynamic animations, minimal lit OLED pixels, subtle pixel shift on each
 * ambient tick to protect the Pixel Watch 4 OLED display).
 */
@Composable
fun AmbientVinylScreen(
    playback: WearPlaybackState,
    artworkBitmap: Bitmap?,
    ambientUpdateTick: Int,
    modifier: Modifier = Modifier,
) {
    // Subtle ±2px burn-in protection shift on each ambient minute tick
    val burnInOffset = remember(ambientUpdateTick) {
        when (ambientUpdateTick % 4) {
            0 -> IntOffset(0, 0)
            1 -> IntOffset(2, 1)
            2 -> IntOffset(-1, 2)
            else -> IntOffset(-2, -1)
        }
    }

    val accents = LocalOvertoneAccents.current
    val ambientClockStyle = TimeTextDefaults.timeTextStyle(color = accents.ambientClockColor)

    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.24f) })
    }

    val progress = playback.progressFraction(System.currentTimeMillis())
    val (titlePart, _) = remember(playback.title, playback.artistName) {
        val clean = playback.title.trim()
        val short = if (clean.length <= 22) clean else clean.take(21).trimEnd() + "…"
        short to ""
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(OvertoneOledBlack)
            .testTag("ambient_vinyl_screen"),
        contentAlignment = Alignment.Center,
    ) {
        val screenDiameter = minOf(maxWidth, maxHeight)
        val vinylDiameter = screenDiameter * 0.78f
        val coverDiameter = vinylDiameter * 0.44f

        // Dimmed static clock at top tinted to match the album cover
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.75f)
                .offset { burnInOffset },
        ) {
            TimeText { time ->
                timeTextCurvedText(time = time, style = ambientClockStyle)
            }
        }

        // Static, ultra-low-pixel dimmed vinyl outline & subtle grooves
        Box(
            modifier = Modifier
                .size(vinylDiameter)
                .offset { burnInOffset },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)

                // Outer vinyl rim outline only (pure black interior for minimal OLED power draw)
                drawCircle(
                    color = accents.ambientAccentColor.copy(alpha = 0.42f),
                    radius = radius - 1.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx()),
                )

                // Just 4 sparse ultra-dim concentric groove outlines
                for (factor in listOf(0.84f, 0.73f, 0.62f, 0.51f)) {
                    drawCircle(
                        color = accents.ambientAccentColor.copy(alpha = 0.18f),
                        radius = radius * factor,
                        center = center,
                        style = Stroke(width = 0.8.dp.toPx()),
                    )
                }
            }

            // Heavily dimmed, desaturated static album cover center
            Box(
                modifier = Modifier
                    .size(coverDiameter)
                    .clip(CircleShape)
                    .background(Color(0xFF0A0B0F)),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    artworkBitmap != null -> {
                        Image(
                            bitmap = artworkBitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = grayscaleFilter,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(0.32f),
                        )
                    }

                    !playback.artworkUrl.isNullOrBlank() -> {
                        AsyncImage(
                            model = playback.artworkUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = grayscaleFilter,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(0.32f),
                        )
                    }
                }

                // Minimal dim center spindle outline
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension / 2f
                    drawCircle(
                        color = Color(0x40FFFFFF),
                        radius = radius - 0.8.dp.toPx(),
                        center = center,
                        style = Stroke(width = 0.9.dp.toPx()),
                    )
                    drawCircle(
                        color = OvertoneOledBlack,
                        radius = 5.5.dp.toPx(),
                        center = center,
                    )
                    drawCircle(
                        color = Color(0x55D0D5E8),
                        radius = 3.5.dp.toPx(),
                        center = center,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
            }
        }

        // Static dimmed tonearm outline (no glow, no shadow)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .offset { burnInOffset },
        ) {
            val w = size.minDimension
            val center = Offset(size.width / 2f, size.height / 2f)
            val pivot = Offset(center.x + w * 0.46f, center.y - w * 0.43f)
            val mainArmLen = w * 0.365f
            val headLen = w * 0.105f

            val angleDeg = if (playback.isPlaying && playback.hasActiveTrack) {
                99.5f + (progress.coerceIn(0f, 1f) * 20.5f)
            } else {
                86f
            }
            val rad = angleDeg * PI / 180.0
            val elbow = Offset(
                x = pivot.x + (cos(rad) * mainArmLen).toFloat(),
                y = pivot.y + (sin(rad) * mainArmLen).toFloat(),
            )
            val headRad = (angleDeg + 14f) * PI / 180.0
            val tip = Offset(
                x = elbow.x + (cos(headRad) * headLen).toFloat(),
                y = elbow.y + (sin(headRad) * headLen).toFloat(),
            )

            drawLine(
                color = Color(0x55D2D6E4),
                start = pivot,
                end = elbow,
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color(0x66E0E4F0),
                start = elbow,
                end = tip,
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = accents.ambientAccentColor.copy(alpha = 0.65f),
                radius = 2.dp.toPx(),
                center = tip,
            )
        }

        // Dimmed static song title at bottom
        if (titlePart.isNotBlank()) {
            CurvedLayout(
                anchor = 90f,
                angularDirection = CurvedDirection.Angular.CounterClockwise,
                modifier = Modifier
                    .fillMaxSize()
                    .offset { burnInOffset },
            ) {
                curvedRow(
                    modifier = CurvedModifier.padding(
                        outer = 5.dp,
                        inner = 0.dp,
                        before = 0.dp,
                        after = 0.dp,
                    ),
                ) {
                    curvedText(
                        text = titlePart,
                        style = CurvedTextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Normal,
                            color = accents.ambientClockColor.copy(alpha = 0.78f),
                        ),
                    )
                }
            }
        }
    }
}
