package io.saier.overtone.wear.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverColorExtractorTest {

    @Test
    fun warmOrangeCover_producesWarmClockTitleAndPrimaryColors() {
        val orangePixel = (0xFF shl 24) or (0xE8 shl 16) or (0x6A shl 8) or 0x1E
        val darkBorder = (0xFF shl 24) or (0x10 shl 16) or (0x08 shl 8) or 0x05
        val pixels = IntArray(64) { i -> if (i % 3 == 0) darkBorder else orangePixel }

        val seed = CoverColorExtractor.extractSeedColorFromArgb(pixels)
        assertNotNull(seed)

        val theme = CoverColorExtractor.buildThemeFromSeed(seed)
        // Warm orange/amber accent: red channel clearly dominates blue channel
        assertTrue(theme.colorScheme.primary.red > theme.colorScheme.primary.blue + 0.15f)
        assertTrue(theme.accents.clockColor.red > theme.accents.clockColor.blue + 0.12f)
        assertTrue(theme.accents.titleColor.red > theme.accents.titleColor.blue + 0.08f)
        assertTrue(theme.accents.progressFillColor.red > theme.accents.progressFillColor.blue + 0.15f)
    }

    @Test
    fun emeraldCover_producesGreenishClockTitleAndPrimaryColors() {
        val emeraldPixel = (0xFF shl 24) or (0x1A shl 16) or (0xC9 shl 8) or 0x76
        val pixels = IntArray(64) { emeraldPixel }

        val seed = CoverColorExtractor.extractSeedColorFromArgb(pixels)
        assertNotNull(seed)

        val theme = CoverColorExtractor.buildThemeFromSeed(seed)
        assertTrue(theme.colorScheme.primary.green > theme.colorScheme.primary.red + 0.12f)
        assertTrue(theme.accents.clockColor.green > theme.accents.clockColor.red + 0.10f)
        assertTrue(theme.accents.titleColor.green > theme.accents.titleColor.red + 0.08f)
    }

    @Test
    fun nullSeed_returnsDefaultOvertonePeriwinkleTheme() {
        val theme = CoverColorExtractor.buildThemeFromSeed(null)
        assertEquals(OvertonePeriwinkle, theme.colorScheme.primary)
    }
}
