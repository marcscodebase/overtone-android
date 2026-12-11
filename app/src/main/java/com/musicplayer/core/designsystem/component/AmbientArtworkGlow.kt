package com.musicplayer.core.designsystem.component

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Dual-tone tonal glow pair derived from album artwork, tuned to blend harmoniously
 * with Material You surfaces in both Light and Dark themes.
 */
data class ArtworkGlowPalette(
    val primary: Color,
    val secondary: Color,
)

/**
 * Cache entry distinguishing a genuine extracted palette from a negatively cached
 * monochrome cover so B&W artwork is never repeatedly decoded.
 */
sealed interface ArtworkGlowCacheEntry {
    data class Extracted(val palette: ArtworkGlowPalette) : ArtworkGlowCacheEntry
    data object Monochrome : ArtworkGlowCacheEntry
}

/**
 * Lightweight, zero-dependency artwork color extractor tuned for Material 3 Expressive
 * ambient glow layering. Decodes a tiny 64x64 software sample straight from Coil's disk
 * cache on a background dispatcher (~16 KB, never copying full-res GPU bitmaps), uses
 * 24-bucket hue averaging with subtle perimeter weighting (matching YouTube Ambient Mode),
 * and keeps extracted colors faithful to the album art.
 */
object ArtworkColorExtractor {

    private const val HUE_BUCKETS = 24
    private const val SAMPLE_GRID = 20
    private const val DECODE_SAMPLE_PX = 64

    /**
     * Loads and extracts the cover glow palette for [artworkUrl] using Coil's [SingletonImageLoader]
     * with a tiny 64x64 software decode from disk cache, returning the cached or newly extracted
     * [ArtworkGlowCacheEntry].
     */
    suspend fun loadForArtwork(
        context: Context,
        artworkUrl: String,
        isDarkTheme: Boolean,
    ): ArtworkGlowCacheEntry? {
        ArtworkGlowCache.get(artworkUrl, isDarkTheme)?.let { return it }

        val imageLoader = SingletonImageLoader.get(context)
        val request = ImageRequest.Builder(context)
            .data(artworkUrl)
            .diskCacheKey(artworkUrl)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .size(DECODE_SAMPLE_PX, DECODE_SAMPLE_PX)
            .allowHardware(false)
            .build()

        val result = try {
            imageLoader.execute(request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        val success = result as? SuccessResult ?: return null

        val entry = withContext(Dispatchers.Default) {
            val img = success.image
            val bmp = (img as? BitmapImage)?.bitmap
                ?: runCatching { img.toBitmap(width = DECODE_SAMPLE_PX, height = DECODE_SAMPLE_PX) }.getOrNull()
                ?: return@withContext null

            val palette = extractFromBitmap(bmp, isDarkTheme)
            if (palette != null) {
                ArtworkGlowCacheEntry.Extracted(palette)
            } else {
                ArtworkGlowCacheEntry.Monochrome
            }
        } ?: return null

        ArtworkGlowCache.put(artworkUrl, isDarkTheme, entry)
        return entry
    }

    /**
     * Extracts a tuned dual-tone glow palette from an Android [Bitmap], or returns null
     * if the image is predominantly monochrome/achromatic.
     */
    fun extractFromBitmap(
        bitmap: Bitmap,
        isDarkTheme: Boolean,
    ): ArtworkGlowPalette? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null

        val isHardware = bitmap.config == Bitmap.Config.HARDWARE
        val readable: Bitmap = if (isHardware) {
            runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return null
        } else {
            bitmap
        }

        try {
            val width = readable.width
            val height = readable.height
            val stepX = max(1, width / SAMPLE_GRID)
            val stepY = max(1, height / SAMPLE_GRID)
            val cols = (width + stepX - 1) / stepX
            val rows = (height + stepY - 1) / stepY
            val samples = IntArray(cols * rows)
            val isPerimeter = BooleanArray(cols * rows)
            var count = 0

            var row = 0
            var y = stepY / 2
            while (y < height && count < samples.size) {
                var col = 0
                var x = stepX / 2
                val edgeRow = row == 0 || row >= rows - 2
                while (x < width && count < samples.size) {
                    val edgeCol = col == 0 || col >= cols - 2
                    samples[count] = readable.getPixel(x, y)
                    isPerimeter[count] = edgeRow || edgeCol
                    count++
                    col++
                    x += stepX
                }
                row++
                y += stepY
            }

            return extractFromArgbPixels(
                pixels = samples,
                pixelCount = count,
                isDarkTheme = isDarkTheme,
                isPerimeter = isPerimeter,
            )
        } finally {
            if (isHardware && readable !== bitmap && !readable.isRecycled) {
                readable.recycle()
            }
        }
    }

    /**
     * Pure pixel-array extraction entry point so dominant color selection, perimeter weighting,
     * and tonal clamping are unit-tested on the JVM without Android Bitmap dependencies.
     */
    fun extractFromArgbPixels(
        pixels: IntArray,
        pixelCount: Int = pixels.size,
        isDarkTheme: Boolean,
        isPerimeter: BooleanArray? = null,
    ): ArtworkGlowPalette? {
        if (pixelCount <= 0) return null

        val bucketWeight = FloatArray(HUE_BUCKETS)
        val bucketRedSum = DoubleArray(HUE_BUCKETS)
        val bucketGreenSum = DoubleArray(HUE_BUCKETS)
        val bucketBlueSum = DoubleArray(HUE_BUCKETS)
        val hsl = FloatArray(3)

        var chromaticSamples = 0
        val limit = min(pixelCount, pixels.size)
        for (i in 0 until limit) {
            val argb = pixels[i]
            val alpha = (argb ushr 24) and 0xFF
            if (alpha < 128) continue

            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            rgbToHsl(r = r, g = g, b = b, outHsl = hsl)

            val hue = hsl[0]
            val sat = hsl[1]
            val light = hsl[2]

            // Skip near-black, near-white, and neutral gray pixels
            if (sat < 0.12f || light < 0.06f || light > 0.94f) continue

            chromaticSamples += 1
            val lightnessFocus = (1f - abs(light - 0.48f) * 1.15f).coerceIn(0.25f, 1f)
            val perimeterBoost = if (isPerimeter != null && i < isPerimeter.size && isPerimeter[i]) 1.25f else 1f
            val weight = (0.55f + sat * 0.95f) * lightnessFocus * perimeterBoost
            val bucket = ((hue / (360f / HUE_BUCKETS)).toInt()).coerceIn(0, HUE_BUCKETS - 1)

            bucketWeight[bucket] += weight
            bucketRedSum[bucket] += r * weight
            bucketGreenSum[bucket] += g * weight
            bucketBlueSum[bucket] += b * weight
        }

        if (chromaticSamples == 0) return null

        var primaryBucket = -1
        var maxWeight = 0f
        for (b in 0 until HUE_BUCKETS) {
            if (bucketWeight[b] > maxWeight) {
                maxWeight = bucketWeight[b]
                primaryBucket = b
            }
        }
        if (primaryBucket < 0 || maxWeight <= 0f) return null

        val primaryHsl = computeMergedBucketHsl(
            centerBucket = primaryBucket,
            bucketWeight = bucketWeight,
            redSum = bucketRedSum,
            greenSum = bucketGreenSum,
            blueSum = bucketBlueSum,
        )

        var secondaryBucket = -1
        var bestSecondaryWeight = 0f
        for (b in 0 until HUE_BUCKETS) {
            if (bucketWeight[b] <= 0f) continue
            val bucketDiff = circularBucketDistance(primaryBucket, b)
            if (bucketDiff >= 3 && bucketWeight[b] > bestSecondaryWeight) {
                bestSecondaryWeight = bucketWeight[b]
                secondaryBucket = b
            }
        }

        val primaryTuned = tuneForSurface(
            hue = primaryHsl[0],
            saturation = primaryHsl[1],
            lightness = primaryHsl[2],
            isDarkTheme = isDarkTheme,
        )

        val secondaryTuned = if (secondaryBucket >= 0 && bestSecondaryWeight >= maxWeight * 0.28f) {
            val secHsl = computeMergedBucketHsl(
                centerBucket = secondaryBucket,
                bucketWeight = bucketWeight,
                redSum = bucketRedSum,
                greenSum = bucketGreenSum,
                blueSum = bucketBlueSum,
            )
            tuneForSurface(
                hue = secHsl[0],
                saturation = secHsl[1],
                lightness = secHsl[2],
                isDarkTheme = isDarkTheme,
            )
        } else {
            tuneForSurface(
                hue = (primaryHsl[0] + 14f) % 360f,
                saturation = (primaryHsl[1] * 0.92f).coerceAtLeast(0.28f),
                lightness = primaryHsl[2],
                isDarkTheme = isDarkTheme,
            )
        }

        return ArtworkGlowPalette(
            primary = primaryTuned,
            secondary = secondaryTuned,
        )
    }

    private fun computeMergedBucketHsl(
        centerBucket: Int,
        bucketWeight: FloatArray,
        redSum: DoubleArray,
        greenSum: DoubleArray,
        blueSum: DoubleArray,
    ): FloatArray {
        val prev = (centerBucket - 1 + HUE_BUCKETS) % HUE_BUCKETS
        val next = (centerBucket + 1) % HUE_BUCKETS
        val centerW = bucketWeight[centerBucket].toDouble()
        val prevW = bucketWeight[prev] * 0.45
        val nextW = bucketWeight[next] * 0.45
        val totalW = (centerW + prevW + nextW).coerceAtLeast(1e-6)

        val avgR = ((redSum[centerBucket] + redSum[prev] * 0.45 + redSum[next] * 0.45) / totalW)
            .roundToInt().coerceIn(0, 255)
        val avgG = ((greenSum[centerBucket] + greenSum[prev] * 0.45 + greenSum[next] * 0.45) / totalW)
            .roundToInt().coerceIn(0, 255)
        val avgB = ((blueSum[centerBucket] + blueSum[prev] * 0.45 + blueSum[next] * 0.45) / totalW)
            .roundToInt().coerceIn(0, 255)

        val out = FloatArray(3)
        rgbToHsl(avgR, avgG, avgB, out)
        return out
    }

    private fun circularBucketDistance(a: Int, b: Int): Int {
        val diff = abs(a - b)
        return min(diff, HUE_BUCKETS - diff)
    }

    /**
     * Gently bounds saturation and lightness into Material 3 Expressive ambient ranges
     * while preserving the exact perceived hue of the album artwork.
     */
    fun tuneForSurface(
        hue: Float,
        saturation: Float,
        lightness: Float,
        isDarkTheme: Boolean,
    ): Color {
        val normHue = ((hue % 360f) + 360f) % 360f
        val tunedSat = if (isDarkTheme) {
            saturation.coerceIn(0.32f, 0.80f)
        } else {
            saturation.coerceIn(0.30f, 0.74f)
        }
        val tunedLight = if (isDarkTheme) {
            lightness.coerceIn(0.38f, 0.60f)
        } else {
            lightness.coerceIn(0.46f, 0.66f)
        }
        return Color.hsl(normHue, tunedSat, tunedLight)
    }

    internal fun rgbToHsl(r: Int, g: Int, b: Int, outHsl: FloatArray) {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val maxVal = max(rf, max(gf, bf))
        val minVal = min(rf, min(gf, bf))
        val delta = maxVal - minVal
        val l = (maxVal + minVal) * 0.5f

        val h: Float
        val s: Float
        if (delta < 0.00001f) {
            h = 0f
            s = 0f
        } else {
            s = if (l < 0.5f) {
                delta / (maxVal + minVal)
            } else {
                delta / (2f - maxVal - minVal)
            }
            val rawH = when (maxVal) {
                rf -> ((gf - bf) / delta) + (if (gf < bf) 6f else 0f)
                gf -> ((bf - rf) / delta) + 2f
                else -> ((rf - gf) / delta) + 4f
            }
            h = (rawH * 60f) % 360f
        }
        outHsl[0] = h
        outHsl[1] = s.coerceIn(0f, 1f)
        outHsl[2] = l.coerceIn(0f, 1f)
    }
}

/**
 * Tiny in-memory LRU cache of extracted cover glow entries (including negative Monochrome entries)
 * keyed by (artworkUrl, isDarkTheme) so track skipping never re-decodes the same album cover.
 */
object ArtworkGlowCache {
    private val cache = LruCache<String, ArtworkGlowCacheEntry>(64)

    private fun key(artworkUrl: String, isDarkTheme: Boolean): String =
        "${if (isDarkTheme) "D" else "L"}|$artworkUrl"

    fun get(artworkUrl: String, isDarkTheme: Boolean): ArtworkGlowCacheEntry? =
        cache.get(key(artworkUrl, isDarkTheme))

    fun put(artworkUrl: String, isDarkTheme: Boolean, entry: ArtworkGlowCacheEntry) {
        cache.put(key(artworkUrl, isDarkTheme), entry)
    }

    internal fun clearForTesting() {
        cache.evictAll()
    }
}
