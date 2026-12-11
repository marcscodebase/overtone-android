package com.musicplayer.core.designsystem.component

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class MotionMathTest {

    @Test
    fun squigglyPositionToFraction_clampsOutOfBoundsAndDegenerateTracks() {
        assertEquals(0f, SquigglySliderMath.positionToFraction(0f, 20f, 220f), 0.0001f)
        assertEquals(0f, SquigglySliderMath.positionToFraction(20f, 20f, 220f), 0.0001f)
        assertEquals(0.5f, SquigglySliderMath.positionToFraction(120f, 20f, 220f), 0.0001f)
        assertEquals(1f, SquigglySliderMath.positionToFraction(220f, 20f, 220f), 0.0001f)
        assertEquals(1f, SquigglySliderMath.positionToFraction(400f, 20f, 220f), 0.0001f)
        // Degenerate zero-span track must never produce NaN or Infinity
        val degenerate = SquigglySliderMath.positionToFraction(10f, 10f, 10f)
        assertTrue("Expected finite clamped fraction, got $degenerate", degenerate in 0f..1f)
    }

    @Test
    fun squigglyAdvancePhase_wrapsCleanlyWithinTwoPi() {
        val twoPi = (2.0 * PI).toFloat()
        val wrapped = SquigglySliderMath.advancePhase(
            currentPhaseRad = twoPi - 0.1f,
            deltaSeconds = 1.0f,
            angularVelocityRadPerSec = 3.5f,
        )
        assertTrue(wrapped in 0f..twoPi)
        assertEquals((twoPi - 0.1f + 3.5f) % twoPi, wrapped, 0.001f)
    }

    @Test
    fun squigglyEnvelopeWeight_tapersToZeroAtEndpointsAndOneInMiddle() {
        val startWeight = SquigglySliderMath.envelopeWeight(
            xPx = 10f,
            startPx = 10f,
            activeEndPx = 210f,
            fadeLengthPx = 24f,
        )
        val endWeight = SquigglySliderMath.envelopeWeight(
            xPx = 210f,
            startPx = 10f,
            activeEndPx = 210f,
            fadeLengthPx = 24f,
        )
        val midWeight = SquigglySliderMath.envelopeWeight(
            xPx = 110f,
            startPx = 10f,
            activeEndPx = 210f,
            fadeLengthPx = 24f,
        )
        assertEquals(0f, startWeight, 0.001f)
        assertEquals(0f, endWeight, 0.001f)
        assertEquals(1f, midWeight, 0.001f)
    }

    @Test
    fun squigglyWaveOffsetY_flattensWhenAmplitudeFactorIsZero() {
        val flat = SquigglySliderMath.waveOffsetY(
            xPx = 110f,
            startPx = 10f,
            activeEndPx = 210f,
            wavelengthPx = 40f,
            maxAmplitudePx = 10f,
            amplitudeFactor = 0f,
            phaseRad = 1.2f,
            fadeLengthPx = 20f,
        )
        assertEquals(0f, flat, 0.0001f)
    }

    @Test
    fun squigglyWaveOffsetY_staysWithinMaxAmplitudeWhenActive() {
        val maxAmp = 8f
        var sawNonZero = false
        for (i in 0..100) {
            val x = 10f + i * 2f
            val y = SquigglySliderMath.waveOffsetY(
                xPx = x,
                startPx = 10f,
                activeEndPx = 210f,
                wavelengthPx = 40f,
                maxAmplitudePx = maxAmp,
                amplitudeFactor = 1f,
                phaseRad = 0.7f,
                fadeLengthPx = 20f,
            )
            assertTrue("Expected |y| <= $maxAmp but got $y", abs(y) <= maxAmp + 0.001f)
            if (abs(y) > 1f) sawNonZero = true
        }
        assertTrue("Expected wave to displace vertically along active track", sawNonZero)
    }

    @Test
    fun equalizerBarHeight_staysInBoundsAndDistinguishesRestingFromPlaying() {
        val rest0 = EqualizerBarMath.barHeightFraction(barIndex = 0, phaseRadians = 0f, energy = 0f)
        val rest0Later = EqualizerBarMath.barHeightFraction(barIndex = 0, phaseRadians = 2.5f, energy = 0f)
        assertEquals(rest0, rest0Later, 0.0001f)

        var sawVariation = false
        var firstDynamic = -1f
        for (step in 0..20) {
            val phase = step * 0.3f
            for (bar in 0..2) {
                val h = EqualizerBarMath.barHeightFraction(barIndex = bar, phaseRadians = phase, energy = 1f)
                assertTrue("Height out of bounds: $h", h in 0.22f..1.0f)
                if (bar == 0) {
                    if (firstDynamic < 0f) firstDynamic = h
                    else if (abs(h - firstDynamic) > 0.1f) sawVariation = true
                }
            }
        }
        assertTrue("Expected equalizer bar height to animate over phase", sawVariation)

        // Exact 2π periodicity ensures zero height teleport when the infinite transition wraps
        val twoPi = (2.0 * PI).toFloat()
        for (bar in 0..2) {
            val atZero = EqualizerBarMath.barHeightFraction(barIndex = bar, phaseRadians = 0f, energy = 1f)
            val atTwoPi = EqualizerBarMath.barHeightFraction(barIndex = bar, phaseRadians = twoPi, energy = 1f)
            assertEquals("Bar $bar jumped at 2π wrap", atZero, atTwoPi, 0.001f)
        }
    }

    @Test
    fun artworkColorExtractor_returnsNullForMonochromeOrTransparentPixels() {
        val grayPixels = IntArray(64) { 0xFF808080.toInt() }
        assertNull(ArtworkColorExtractor.extractFromArgbPixels(grayPixels, isDarkTheme = true))

        val transparentPixels = IntArray(64) { 0x40FF0000 }
        assertNull(ArtworkColorExtractor.extractFromArgbPixels(transparentPixels, isDarkTheme = true))
    }

    @Test
    fun artworkColorExtractor_extractsAccurateDominantAndHandlesHueWrapAndPerimeter() {
        val colorfulPixels = IntArray(64) { index ->
            if (index < 40) 0xFFE63946.toInt() else 0xFF1D70B8.toInt()
        }
        val darkPalette = ArtworkColorExtractor.extractFromArgbPixels(
            pixels = colorfulPixels,
            isDarkTheme = true,
        )
        val lightPalette = ArtworkColorExtractor.extractFromArgbPixels(
            pixels = colorfulPixels,
            isDarkTheme = false,
        )
        assertTrue("Expected palette for colorful artwork in dark theme", darkPalette != null)
        assertTrue("Expected palette for colorful artwork in light theme", lightPalette != null)
        assertNotEquals(darkPalette!!.primary.toArgb(), darkPalette.secondary.toArgb())

        // Dominant warm red cover with 4 tiny neon-green specks must still select red
        val mostlyRedWithGreenSpecks = IntArray(100) { idx ->
            if (idx < 96) 0xFFB8292F.toInt() else 0xFF00FF00.toInt()
        }
        val redCoverPalette = ArtworkColorExtractor.extractFromArgbPixels(
            pixels = mostlyRedWithGreenSpecks,
            isDarkTheme = true,
        )!!
        assertTrue(
            "Expected red channel to dominate green channel, got ${redCoverPalette.primary}",
            redCoverPalette.primary.red > redCoverPalette.primary.green * 1.4f,
        )

        // Hue wraparound across 0°/360° (buckets 0 and 23): red-orange + red-crimson must stay red
        val redWrapPixels = IntArray(40) { idx ->
            if (idx % 2 == 0) 0xFFE5251A.toInt() else 0xFFE51A3B.toInt()
        }
        val wrapPalette = ArtworkColorExtractor.extractFromArgbPixels(
            pixels = redWrapPixels,
            isDarkTheme = true,
        )!!
        assertTrue(
            "Expected red wraparound to remain strongly red, got ${wrapPalette.primary}",
            wrapPalette.primary.red > wrapPalette.primary.blue * 1.4f &&
                wrapPalette.primary.red > wrapPalette.primary.green * 1.4f,
        )

        // Equal split between blue (perimeter) and orange (interior): perimeter boost picks blue
        val splitPixels = IntArray(40) { idx ->
            if (idx < 20) 0xFF1E66D0.toInt() else 0xFFD97220.toInt()
        }
        val perimeterMask = BooleanArray(40) { idx -> idx < 20 }
        val perimeterPalette = ArtworkColorExtractor.extractFromArgbPixels(
            pixels = splitPixels,
            isDarkTheme = true,
            isPerimeter = perimeterMask,
        )!!
        assertTrue(
            "Expected perimeter blue color to win tie, got ${perimeterPalette.primary}",
            perimeterPalette.primary.blue > perimeterPalette.primary.red,
        )
    }
}
