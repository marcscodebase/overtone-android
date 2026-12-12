package io.saier.overtone.wear.ui.theme

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Extended dynamic accent tokens derived from the active album cover, complementing
 * Wear Material 3's [ColorScheme] for the Retro Vinyl screen, curved clock, and Ambient Mode.
 */
data class OvertoneDynamicAccents(
    val clockColor: Color = Color(0xFFD5DCFF),
    val titleColor: Color = Color(0xFFECF0FF),
    val artistColor: Color = Color(0xFFC0C6DF),
    val progressFillColor: Color = Color(0xFF5D71C7),
    val progressTrackColor: Color = Color(0xFF1D1F2C),
    val ambientClockColor: Color = Color(0xFF8C94B5),
    val ambientAccentColor: Color = Color(0xFF7B85AD),
)

data class OvertoneCoverTheme(
    val colorScheme: ColorScheme,
    val accents: OvertoneDynamicAccents,
)

/**
 * Fast, dependency-free cover-art color extractor & Material 3 Wear OLED palette generator.
 *
 * Samples a scaled 24×24 bitmap into 36 hue buckets weighted by saturation & mid-brightness
 * vibrance so vivid album accents win over dark/neutral backgrounds, then constructs a
 * WCAG-friendly OLED color scheme with guaranteed contrast for the curved clock and title.
 */
object CoverColorExtractor {

    private const val SAMPLE_SIZE = 24
    private const val HUE_BINS = 36

    fun extractSeedColor(bitmap: Bitmap): Color? {
        if (bitmap.width <= 0 || bitmap.height <= 0 || bitmap.isRecycled) return null

        val softwareBitmap = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else {
            bitmap
        }

        val scaled = try {
            Bitmap.createScaledBitmap(softwareBitmap, SAMPLE_SIZE, SAMPLE_SIZE, true)
        } catch (_: Throwable) {
            if (softwareBitmap !== bitmap) softwareBitmap.recycle()
            return null
        }

        val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
        try {
            scaled.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
        } finally {
            if (scaled !== softwareBitmap) scaled.recycle()
            if (softwareBitmap !== bitmap) softwareBitmap.recycle()
        }

        return extractSeedColorFromArgb(pixels)
    }

    /**
     * Pure-Kotlin pixel classifier (also unit-testable on JVM without Android graphics).
     */
    fun extractSeedColorFromArgb(pixels: IntArray): Color? {
        if (pixels.isEmpty()) return null

        val binWeight = FloatArray(HUE_BINS)
        val binR = FloatArray(HUE_BINS)
        val binG = FloatArray(HUE_BINS)
        val binB = FloatArray(HUE_BINS)

        var fallbackWeight = 0f
        var fallbackR = 0f
        var fallbackG = 0f
        var fallbackB = 0f

        for (argb in pixels) {
            val alpha = (argb ushr 24) and 0xFF
            if (alpha < 180) continue

            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC
            val v = maxC
            val s = if (maxC > 0f) delta / maxC else 0f

            // Ignore pure black / near-black shadow pixels
            if (v < 0.14f) continue

            // Accumulate general non-black fallback for grayscale/monochrome covers
            val neutralW = 1f - abs(v - 0.55f)
            if (neutralW > 0f) {
                fallbackWeight += neutralW
                fallbackR += r * neutralW
                fallbackG += g * neutralW
                fallbackB += b * neutralW
            }

            // Skip near-neutral/white pixels from chromatic hue voting
            if (s < 0.12f || (s < 0.16f && v > 0.88f)) continue

            val hue = rgbToHueDegrees(r, g, b, maxC, delta)
            val bin = ((hue / 360f) * HUE_BINS).toInt().coerceIn(0, HUE_BINS - 1)

            // Favor vivid, mid-to-bright cover accents over murky dark tones
            val vibranceWeight = (0.2f + s * s * 3.4f) * (1.05f - abs(v - 0.64f) * 0.85f).coerceAtLeast(0.15f)
            binWeight[bin] += vibranceWeight
            binR[bin] += r * vibranceWeight
            binG[bin] += g * vibranceWeight
            binB[bin] += b * vibranceWeight
        }

        // Find dominant chromatic hue bin (smooth across immediate neighbor bins for stability)
        var bestBin = -1
        var bestScore = 0f
        for (i in 0 until HUE_BINS) {
            val prev = (i - 1 + HUE_BINS) % HUE_BINS
            val next = (i + 1) % HUE_BINS
            val smoothed = binWeight[i] + 0.35f * (binWeight[prev] + binWeight[next])
            if (smoothed > bestScore) {
                bestScore = smoothed
                bestBin = i
            }
        }

        if (bestBin >= 0 && binWeight[bestBin] > 0.25f) {
            val w = binWeight[bestBin]
            return Color(
                red = (binR[bestBin] / w).coerceIn(0f, 1f),
                green = (binG[bestBin] / w).coerceIn(0f, 1f),
                blue = (binB[bestBin] / w).coerceIn(0f, 1f),
                alpha = 1f,
            )
        }

        if (fallbackWeight > 0f) {
            return Color(
                red = (fallbackR / fallbackWeight).coerceIn(0f, 1f),
                green = (fallbackG / fallbackWeight).coerceIn(0f, 1f),
                blue = (fallbackB / fallbackWeight).coerceIn(0f, 1f),
                alpha = 1f,
            )
        }

        return null
    }

    fun buildThemeFromSeed(seed: Color?): OvertoneCoverTheme {
        if (seed == null) return DefaultOvertoneCoverTheme

        val (hue, sat, _) = rgbToHsl(seed.red, seed.green, seed.blue)

        // Monochrome / grayscale cover art -> refined platinum/silver OLED palette
        if (sat < 0.10f) {
            val scheme = ColorScheme(
                primary = Color(0xFFD6DBE6),
                primaryDim = Color(0xFF9EA6B8),
                primaryContainer = Color(0xFF343842),
                onPrimary = Color(0xFF14161C),
                onPrimaryContainer = Color(0xFFECEFF6),
                secondary = Color(0xFFC2C6D0),
                secondaryDim = Color(0xFF959AA6),
                secondaryContainer = Color(0xFF2B2E36),
                onSecondary = Color(0xFF181A20),
                onSecondaryContainer = Color(0xFFE5E8F0),
                tertiary = Color(0xFFB4BAC8),
                tertiaryDim = Color(0xFF8C92A0),
                tertiaryContainer = Color(0xFF2E313B),
                onTertiary = Color(0xFF16181E),
                onTertiaryContainer = Color(0xFFE0E4EE),
                surfaceContainerLow = Color(0xFF121316),
                surfaceContainer = Color(0xFF1C1E24),
                surfaceContainerHigh = Color(0xFF272A32),
                onSurface = Color(0xFFF3F5F9),
                onSurfaceVariant = Color(0xFFA6ACBA),
                outline = Color(0xFF5D6270),
                outlineVariant = Color(0xFF30343E),
                background = OvertoneOledBlack,
                onBackground = Color(0xFFF3F5F9),
                error = Color(0xFFFFB4AB),
                errorDim = Color(0xFFE58C82),
                errorContainer = Color(0xFF690005),
                onError = Color(0xFF690005),
                onErrorContainer = Color(0xFFFFDAD6),
            )
            return OvertoneCoverTheme(
                colorScheme = scheme,
                accents = OvertoneDynamicAccents(
                    clockColor = Color(0xFFE2E6F0),
                    titleColor = Color(0xFFF2F5FA),
                    artistColor = Color(0xFFB4BAC8),
                    progressFillColor = Color(0xFF9EA6B8),
                    progressTrackColor = Color(0xFF20222A),
                    ambientClockColor = Color(0xFF9096A4),
                    ambientAccentColor = Color(0xFF7D8392),
                ),
            )
        }

        val accentSat = sat.coerceIn(0.45f, 0.84f)
        val secondaryHue = (hue + 24f) % 360f
        val tertiaryHue = (hue + 52f) % 360f

        val primary = hslToColor(hue, accentSat, 0.77f)
        val primaryDim = hslToColor(hue, (accentSat * 0.96f).coerceIn(0.48f, 0.82f), 0.56f)
        val primaryContainer = hslToColor(hue, (accentSat * 0.62f).coerceIn(0.26f, 0.54f), 0.23f)
        val onPrimary = hslToColor(hue, (accentSat * 0.68f).coerceIn(0.28f, 0.58f), 0.13f)
        val onPrimaryContainer = hslToColor(hue, (accentSat * 0.60f).coerceIn(0.25f, 0.52f), 0.91f)

        val secondary = hslToColor(secondaryHue, (accentSat * 0.54f).coerceIn(0.24f, 0.48f), 0.78f)
        val secondaryDim = hslToColor(secondaryHue, (accentSat * 0.48f).coerceIn(0.22f, 0.44f), 0.60f)
        val secondaryContainer = hslToColor(secondaryHue, (accentSat * 0.42f).coerceIn(0.18f, 0.38f), 0.21f)
        val onSecondary = hslToColor(secondaryHue, (accentSat * 0.50f).coerceIn(0.20f, 0.45f), 0.14f)
        val onSecondaryContainer = hslToColor(secondaryHue, (accentSat * 0.45f).coerceIn(0.20f, 0.42f), 0.90f)

        val tertiary = hslToColor(tertiaryHue, (accentSat * 0.62f).coerceIn(0.30f, 0.58f), 0.80f)
        val tertiaryDim = hslToColor(tertiaryHue, (accentSat * 0.55f).coerceIn(0.26f, 0.50f), 0.62f)
        val tertiaryContainer = hslToColor(tertiaryHue, (accentSat * 0.48f).coerceIn(0.22f, 0.44f), 0.23f)
        val onTertiary = hslToColor(tertiaryHue, (accentSat * 0.55f).coerceIn(0.24f, 0.48f), 0.14f)
        val onTertiaryContainer = hslToColor(tertiaryHue, (accentSat * 0.52f).coerceIn(0.24f, 0.48f), 0.91f)

        val surfaceLow = hslToColor(hue, (accentSat * 0.28f).coerceIn(0.10f, 0.24f), 0.085f)
        val surface = hslToColor(hue, (accentSat * 0.32f).coerceIn(0.12f, 0.26f), 0.125f)
        val surfaceHigh = hslToColor(hue, (accentSat * 0.36f).coerceIn(0.15f, 0.30f), 0.175f)
        val onSurface = hslToColor(hue, (accentSat * 0.32f).coerceIn(0.14f, 0.28f), 0.94f)
        val onSurfaceVariant = hslToColor(hue, (accentSat * 0.38f).coerceIn(0.18f, 0.36f), 0.72f)
        val outline = hslToColor(hue, (accentSat * 0.28f).coerceIn(0.12f, 0.26f), 0.40f)
        val outlineVariant = hslToColor(hue, (accentSat * 0.26f).coerceIn(0.10f, 0.24f), 0.22f)

        val clockColor = hslToColor(hue, (accentSat * 0.84f).coerceIn(0.40f, 0.74f), 0.83f)
        val titleColor = hslToColor(hue, (accentSat * 0.74f).coerceIn(0.34f, 0.66f), 0.88f)
        val artistColor = hslToColor(secondaryHue, (accentSat * 0.48f).coerceIn(0.22f, 0.44f), 0.75f)
        val progressTrack = hslToColor(hue, (accentSat * 0.36f).coerceIn(0.15f, 0.30f), 0.145f)
        val ambientClock = hslToColor(hue, (accentSat * 0.55f).coerceIn(0.24f, 0.48f), 0.62f)
        val ambientAccent = hslToColor(hue, (accentSat * 0.62f).coerceIn(0.28f, 0.54f), 0.56f)

        val scheme = ColorScheme(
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
            error = Color(0xFFFFB4AB),
            errorDim = Color(0xFFE58C82),
            errorContainer = Color(0xFF690005),
            onError = Color(0xFF690005),
            onErrorContainer = Color(0xFFFFDAD6),
        )

        return OvertoneCoverTheme(
            colorScheme = scheme,
            accents = OvertoneDynamicAccents(
                clockColor = clockColor,
                titleColor = titleColor,
                artistColor = artistColor,
                progressFillColor = primaryDim,
                progressTrackColor = progressTrack,
                ambientClockColor = ambientClock,
                ambientAccentColor = ambientAccent,
            ),
        )
    }

    private fun rgbToHueDegrees(r: Float, g: Float, b: Float, maxC: Float, delta: Float): Float {
        if (delta <= 1e-5f) return 0f
        val h = when (maxC) {
            r -> ((g - b) / delta) % 6f
            g -> ((b - r) / delta) + 2f
            else -> ((r - g) / delta) + 4f
        } * 60f
        return if (h < 0f) h + 360f else h
    }

    internal fun rgbToHsl(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) / 2f
        val s = if (delta <= 1e-5f) {
            0f
        } else {
            delta / (1f - abs(2f * l - 1f))
        }
        val h = rgbToHueDegrees(r, g, b, maxC, delta)
        return Triple(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    internal fun hslToColor(hue: Float, sat: Float, light: Float): Color {
        val h = ((hue % 360f) + 360f) % 360f
        val s = sat.coerceIn(0f, 1f)
        val l = light.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f

        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }

    @Suppress("unused")
    fun argbOf(r: Int, g: Int, b: Int): Int = AndroidColor.rgb(r, g, b)
}
