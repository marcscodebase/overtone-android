package com.musicplayer.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * Theme-aware rendering of the Overtone harmonic-ring brand mark: the fundamental outer ring,
 * rising harmonic overtone ring, and pure core dot. Uses [color] with the same optical alpha
 * hierarchy as the launcher icon and macOS menu-bar template mark.
 */
@Composable
fun OvertoneLogoMark(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Canvas(modifier = modifier) {
        if (size.minDimension <= 0f) return@Canvas
        val scale = size.minDimension / 108f
        val offsetX = (size.width - 108f * scale) / 2f
        val offsetY = (size.height - 108f * scale) / 2f
        fun point(x: Float, y: Float) = Offset(offsetX + x * scale, offsetY + y * scale)

        drawCircle(
            color = color,
            radius = 25f * scale,
            center = point(54f, 54f),
            style = Stroke(width = 4.4f * scale),
        )
        drawCircle(
            color = color.copy(alpha = 0.62f),
            radius = 14.2f * scale,
            center = point(54f, 50.5f),
            style = Stroke(width = 4.0f * scale),
        )
        drawCircle(
            color = color.copy(alpha = 0.92f),
            radius = 4.6f * scale,
            center = point(54f, 48f),
        )
    }
}
