package io.saier.overtone.wear.ui.theme

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val OvertoneOledBlack = Color(0xFF000000)
val OvertonePeriwinkle = Color(0xFFB8C4FF)
val OvertoneOnPeriwinkle = Color(0xFF151C3D)
val OvertonePeriwinkleDim = Color(0xFF2D3866)
val OvertoneSurfaceContainer = Color(0xFF1A1B24)
val OvertoneSurfaceContainerHigh = Color(0xFF262836)
val OvertoneTextPrimary = Color(0xFFF2F3FA)
val OvertoneTextSecondary = Color(0xFF9EA3B8)

internal val OvertoneFallbackColorScheme = ColorScheme(
    primary = OvertonePeriwinkle,
    primaryDim = Color(0xFF93A3F5),
    primaryContainer = OvertonePeriwinkleDim,
    onPrimary = OvertoneOnPeriwinkle,
    onPrimaryContainer = Color(0xFFE0E5FF),
    secondary = Color(0xFFC5C6DF),
    secondaryDim = Color(0xFF9D9FB8),
    secondaryContainer = Color(0xFF333647),
    onSecondary = Color(0xFF1F2132),
    onSecondaryContainer = Color(0xFFE2E4F8),
    tertiary = Color(0xFFE7B8DC),
    tertiaryDim = Color(0xFFC596BA),
    tertiaryContainer = Color(0xFF4B2B45),
    onTertiary = Color(0xFF341630),
    onTertiaryContainer = Color(0xFFFFD8F4),
    surfaceContainerLow = Color(0xFF12131A),
    surfaceContainer = OvertoneSurfaceContainer,
    surfaceContainerHigh = OvertoneSurfaceContainerHigh,
    onSurface = OvertoneTextPrimary,
    onSurfaceVariant = OvertoneTextSecondary,
    outline = Color(0xFF565A6E),
    outlineVariant = Color(0xFF2E3140),
    background = OvertoneOledBlack,
    onBackground = OvertoneTextPrimary,
    error = Color(0xFFFFB4AB),
    errorDim = Color(0xFFE58C82),
    errorContainer = Color(0xFF690005),
    onError = Color(0xFF690005),
    onErrorContainer = Color(0xFFFFDAD6),
)

internal val DefaultOvertoneCoverTheme = OvertoneCoverTheme(
    colorScheme = OvertoneFallbackColorScheme,
    accents = OvertoneDynamicAccents(),
)

val LocalOvertoneAccents = staticCompositionLocalOf { OvertoneDynamicAccents() }

/**
 * Dynamic cover-art-adaptive Wear OS theme.
 *
 * Extracts a vibrant OLED-safe Material 3 palette + custom curved clock & title accents
 * from [artworkBitmap] (or [artworkUrl] via Coil when running against a direct/mock server)
 * and smoothly cross-fades the entire Wear OS UI whenever the track cover changes.
 */
@Composable
fun OvertoneWearTheme(
    artworkBitmap: Bitmap? = null,
    artworkUrl: String? = null,
    artworkKey: String? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var targetTheme by remember { mutableStateOf(DefaultOvertoneCoverTheme) }

    LaunchedEffect(artworkBitmap, artworkUrl, artworkKey) {
        val seed: Color? = when {
            artworkBitmap != null -> withContext(Dispatchers.Default) {
                CoverColorExtractor.extractSeedColor(artworkBitmap)
            }

            !artworkUrl.isNullOrBlank() -> withContext(Dispatchers.IO) {
                runCatching {
                    val request = ImageRequest.Builder(context)
                        .data(artworkUrl)
                        .size(64)
                        .allowHardware(false)
                        .build()
                    val result = SingletonImageLoader.get(context).execute(request)
                    val loadedBitmap = (result as? SuccessResult)?.image?.toBitmap()
                    loadedBitmap?.let { CoverColorExtractor.extractSeedColor(it) }
                }.getOrNull()
            }

            else -> null
        }

        targetTheme = CoverColorExtractor.buildThemeFromSeed(seed)
    }

    val spec = remember { tween<Color>(durationMillis = 450) }
    val targetScheme = targetTheme.colorScheme
    val targetAccents = targetTheme.accents

    val primary by animateColorAsState(targetScheme.primary, spec, label = "dynPrimary")
    val primaryDim by animateColorAsState(targetScheme.primaryDim, spec, label = "dynPrimaryDim")
    val primaryContainer by animateColorAsState(targetScheme.primaryContainer, spec, label = "dynPrimaryCont")
    val onPrimary by animateColorAsState(targetScheme.onPrimary, spec, label = "dynOnPrimary")
    val onPrimaryContainer by animateColorAsState(targetScheme.onPrimaryContainer, spec, label = "dynOnPrimaryCont")
    val secondary by animateColorAsState(targetScheme.secondary, spec, label = "dynSecondary")
    val secondaryDim by animateColorAsState(targetScheme.secondaryDim, spec, label = "dynSecondaryDim")
    val secondaryContainer by animateColorAsState(targetScheme.secondaryContainer, spec, label = "dynSecondaryCont")
    val onSecondary by animateColorAsState(targetScheme.onSecondary, spec, label = "dynOnSecondary")
    val onSecondaryContainer by animateColorAsState(targetScheme.onSecondaryContainer, spec, label = "dynOnSecondaryCont")
    val tertiary by animateColorAsState(targetScheme.tertiary, spec, label = "dynTertiary")
    val tertiaryDim by animateColorAsState(targetScheme.tertiaryDim, spec, label = "dynTertiaryDim")
    val tertiaryContainer by animateColorAsState(targetScheme.tertiaryContainer, spec, label = "dynTertiaryCont")
    val onTertiary by animateColorAsState(targetScheme.onTertiary, spec, label = "dynOnTertiary")
    val onTertiaryContainer by animateColorAsState(targetScheme.onTertiaryContainer, spec, label = "dynOnTertiaryCont")
    val surfaceLow by animateColorAsState(targetScheme.surfaceContainerLow, spec, label = "dynSurfLow")
    val surface by animateColorAsState(targetScheme.surfaceContainer, spec, label = "dynSurf")
    val surfaceHigh by animateColorAsState(targetScheme.surfaceContainerHigh, spec, label = "dynSurfHigh")
    val onSurface by animateColorAsState(targetScheme.onSurface, spec, label = "dynOnSurf")
    val onSurfaceVariant by animateColorAsState(targetScheme.onSurfaceVariant, spec, label = "dynOnSurfVar")
    val outline by animateColorAsState(targetScheme.outline, spec, label = "dynOutline")
    val outlineVariant by animateColorAsState(targetScheme.outlineVariant, spec, label = "dynOutlineVar")

    val clockColor by animateColorAsState(targetAccents.clockColor, spec, label = "dynClock")
    val titleColor by animateColorAsState(targetAccents.titleColor, spec, label = "dynTitle")
    val artistColor by animateColorAsState(targetAccents.artistColor, spec, label = "dynArtist")
    val progressFill by animateColorAsState(targetAccents.progressFillColor, spec, label = "dynProgFill")
    val progressTrack by animateColorAsState(targetAccents.progressTrackColor, spec, label = "dynProgTrack")
    val ambientClock by animateColorAsState(targetAccents.ambientClockColor, spec, label = "dynAmbClock")
    val ambientAccent by animateColorAsState(targetAccents.ambientAccentColor, spec, label = "dynAmbAccent")

    val animatedScheme = ColorScheme(
        primary = primary,
        primaryDim = primaryDim,
        primaryContainer = primaryContainer,
        onPrimary = onPrimary,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        secondaryDim = secondaryDim,
        secondaryContainer = secondaryContainer,
        onSecondary = onSecondary,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        tertiaryDim = tertiaryDim,
        tertiaryContainer = tertiaryContainer,
        onTertiary = onTertiary,
        onTertiaryContainer = onTertiaryContainer,
        surfaceContainerLow = surfaceLow,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceHigh,
        onSurface = onSurface,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline,
        outlineVariant = outlineVariant,
        background = OvertoneOledBlack,
        onBackground = onSurface,
        error = targetScheme.error,
        errorDim = targetScheme.errorDim,
        errorContainer = targetScheme.errorContainer,
        onError = targetScheme.onError,
        onErrorContainer = targetScheme.onErrorContainer,
    )

    val animatedAccents = OvertoneDynamicAccents(
        clockColor = clockColor,
        titleColor = titleColor,
        artistColor = artistColor,
        progressFillColor = progressFill,
        progressTrackColor = progressTrack,
        ambientClockColor = ambientClock,
        ambientAccentColor = ambientAccent,
    )

    CompositionLocalProvider(LocalOvertoneAccents provides animatedAccents) {
        MaterialTheme(
            colorScheme = animatedScheme,
            content = content,
        )
    }
}
